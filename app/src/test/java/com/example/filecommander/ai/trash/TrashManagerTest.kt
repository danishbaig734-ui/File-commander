package com.example.filecommander.ai.trash

import com.example.filecommander.ai.FileScan
import com.example.filecommander.engine.ops.OpExecutor
import com.example.filecommander.engine.ops.TRASH_DIR_NAME
import com.example.filecommander.engine.ops.TrashManifest
import com.example.filecommander.engine.ops.TrashOp
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TrashManagerTest {

  @get:Rule val tempFolder = TemporaryFolder()

  private fun writeFile(base: Path, rel: String, content: String): Path {
    val file = base.resolve(rel)
    Files.createDirectories(file.parent)
    Files.write(file, content.toByteArray())
    return file
  }

  @Test
  fun `trashing files and loading runs groups newest first with sizes and original paths`() =
    runTest {
      val root = tempFolder.newFolder("Downloads").toPath()
      val f1 = writeFile(root, "sub/old.pdf", "123456")
      val f2 = writeFile(root, "dup.apk", "abcdefg")

      OpExecutor.execute(listOf(TrashOp(f1, root, "run-1", "sub/old.pdf", "Obsolete")))
      Thread.sleep(15)
      OpExecutor.execute(listOf(TrashOp(f2, root, "run-2", "dup.apk", "Duplicate")))

      val summary = TrashManager.loadSummary(root)
      assertEquals(2, summary.fileCount)
      assertEquals(13L, summary.totalSizeBytes)

      val runs = TrashManager.loadRuns(root)
      assertEquals(2, runs.size)
      assertEquals("run-2", runs[0].runId) // newest first
      assertEquals("run-1", runs[1].runId)
      assertEquals("sub/old.pdf", runs[1].items[0].originalRelativePath)
      assertEquals("Obsolete", runs[1].items[0].reason)
      assertEquals(6L, runs[1].items[0].sizeBytes)

      // Confirm AI FileScan never scans .filecommander_trash
      val scanned = FileScan.scan(root, recursive = true)
      assertTrue(scanned.isEmpty())
    }

  @Test
  fun `corrupt or missing manifest falls back to listing files generically`() = runTest {
    val root = tempFolder.newFolder("CorruptTrash").toPath()
    val runDir = root.resolve(TRASH_DIR_NAME).resolve("run-broken")
    writeFile(runDir, "nested/orphan.txt", "hello")
    writeFile(runDir, "manifest.json", "{corrupt json")

    val runs = TrashManager.loadRuns(root)

    assertEquals(1, runs.size)
    assertEquals(1, runs[0].items.size)
    assertEquals("nested/orphan.txt", runs[0].items[0].originalRelativePath)
    assertEquals("orphan.txt", runs[0].items[0].name)
    assertFalse(runs[0].items[0].hasManifest)
  }

  @Test
  fun `restore recreates missing parents, avoids overwrite, updates manifest, and deletes empty run`() =
    runTest {
      val root = tempFolder.newFolder("RestoreRoot").toPath()
      val f1 = writeFile(root, "docs/report.pdf", "trashed-content")
      val f2 = writeFile(root, "keep.txt", "second-trashed")

      OpExecutor.execute(
        listOf(
          TrashOp(f1, root, "run-r1", "docs/report.pdf", "Test"),
          TrashOp(f2, root, "run-r1", "keep.txt", "Test 2"),
        )
      )

      // Recreate conflicting file at original destination for f1
      writeFile(root, "docs/report.pdf", "existing-newer-content")

      val run = TrashManager.loadRuns(root).single()
      val item1 = run.items.first { it.originalRelativePath == "docs/report.pdf" }
      val restored1 = TrashManager.restoreItem(root, item1)

      assertTrue(restored1.isSuccess)
      assertEquals("report (1).pdf", restored1.getOrNull()?.fileName?.toString())
      assertEquals(
        "existing-newer-content",
        String(Files.readAllBytes(root.resolve("docs/report.pdf"))),
      )
      assertEquals(
        "trashed-content",
        String(Files.readAllBytes(root.resolve("docs/report (1).pdf"))),
      )

      // Manifest still contains f2 only
      val manifestFile = root.resolve(TRASH_DIR_NAME).resolve("run-r1/manifest.json")
      val manifest =
        Json.decodeFromString(TrashManifest.serializer(), String(Files.readAllBytes(manifestFile)))
      assertEquals(1, manifest.entries.size)
      assertEquals("keep.txt", manifest.entries[0].originalRelativePath)

      // Restoring final item deletes manifest and empty run directory
      val updatedRun = TrashManager.loadRuns(root).single()
      val item2 = updatedRun.items.single()
      val restored2 = TrashManager.restoreItem(root, item2)
      assertTrue(restored2.isSuccess)
      assertEquals("second-trashed", String(Files.readAllBytes(root.resolve("keep.txt"))))
      assertFalse(Files.exists(manifestFile))
      assertFalse(Files.exists(root.resolve(TRASH_DIR_NAME).resolve("run-r1")))
    }

  @Test
  fun `restoreRun restores all items and emptyTrash removes all run folders`() = runTest {
    val root = tempFolder.newFolder("BulkTrash").toPath()
    val a = writeFile(root, "a/one.txt", "1")
    val b = writeFile(root, "b/two.txt", "2")
    val c = writeFile(root, "c/three.txt", "3")

    OpExecutor.execute(
      listOf(
        TrashOp(a, root, "run-restore", "a/one.txt", null),
        TrashOp(b, root, "run-restore", "b/two.txt", null),
      )
    )
    OpExecutor.execute(listOf(TrashOp(c, root, "run-empty", "c/three.txt", null)))

    val runs = TrashManager.loadRuns(root)
    val restoreRun = runs.first { it.runId == "run-restore" }
    val restoreResult = TrashManager.restoreRun(root, restoreRun)
    assertEquals(2, restoreResult.restored)
    assertTrue(restoreResult.failures.isEmpty())
    assertTrue(Files.exists(root.resolve("a/one.txt")))
    assertTrue(Files.exists(root.resolve("b/two.txt")))

    // Empty remaining trash
    val deletedRuns = TrashManager.emptyTrash(root)
    assertEquals(1, deletedRuns)
    assertEquals(0, TrashManager.loadSummary(root).fileCount)
    assertFalse(Files.exists(root.resolve(TRASH_DIR_NAME).resolve("run-empty")))
  }

  @Test
  fun `formatBytes produces readable units`() {
    assertEquals("512 B", TrashManager.formatBytes(512L))
    assertEquals("2 KB", TrashManager.formatBytes(2048L))
    assertEquals("1.5 MB", TrashManager.formatBytes((1.5 * 1024 * 1024).toLong()))
    assertEquals("340 MB", TrashManager.formatBytes(340L * 1024 * 1024))
    assertEquals("1.2 GB", TrashManager.formatBytes((1.2 * 1024 * 1024 * 1024).toLong()))
  }
}
