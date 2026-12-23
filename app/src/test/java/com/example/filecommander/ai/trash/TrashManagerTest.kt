package com.example.filecommander.ai.trash

import com.example.filecommander.ai.FileScan
import com.example.filecommander.data.Condition
import com.example.filecommander.data.ConflictPolicy
import com.example.filecommander.data.Rule as FileRule
import com.example.filecommander.engine.compileRule
import com.example.filecommander.engine.ops.OpExecutor
import com.example.filecommander.engine.ops.TRASH_DIR_NAME
import com.example.filecommander.engine.ops.TrashManifest
import com.example.filecommander.engine.ops.TrashOp
import com.example.filecommander.engine.scan as scanRule
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TrashManagerTest {

  @get:Rule val tempFolder = TemporaryFolder()
  private lateinit var storageRoot: Path
  private lateinit var unifiedTrash: Path

  @Before
  fun setUp() {
    storageRoot = tempFolder.newFolder("StorageRoot").toPath().toAbsolutePath().normalize()
    unifiedTrash = storageRoot.resolve(TRASH_DIR_NAME).normalize()
    TrashManager.setRootsForTest(storageRoot = storageRoot, trashRoot = unifiedTrash)
  }

  @After
  fun tearDown() {
    TrashManager.setRootsForTest(storageRoot = null, trashRoot = null)
  }

  private fun writeFile(base: Path, rel: String, content: String): Path {
    val file = base.resolve(rel)
    Files.createDirectories(file.parent)
    Files.write(file, content.toByteArray())
    return file
  }

  @Test
  fun `trashing from Documents and Archive stores both in unified global trash with separate runs`() =
    runTest {
      val docsRoot = storageRoot.resolve("Documents")
      val archiveRoot = storageRoot.resolve("Archive")
      val f1 = writeFile(docsRoot, "sub/old.pdf", "123456")
      val f2 = writeFile(archiveRoot, "dup.apk", "abcdefg")

      OpExecutor.execute(listOf(TrashOp(f1, docsRoot, "run-docs", "sub/old.pdf", "Obsolete")))
      Thread.sleep(15)
      OpExecutor.execute(listOf(TrashOp(f2, archiveRoot, "run-archive", "dup.apk", "Duplicate")))

      // No per-folder trash directories should be created.
      assertFalse(Files.exists(docsRoot.resolve(TRASH_DIR_NAME)))
      assertFalse(Files.exists(archiveRoot.resolve(TRASH_DIR_NAME)))
      assertTrue(Files.exists(unifiedTrash.resolve("run-docs/Documents/sub/old.pdf")))
      assertTrue(Files.exists(unifiedTrash.resolve("run-archive/Archive/dup.apk")))

      val summary = TrashManager.loadSummary()
      assertEquals(2, summary.fileCount)
      assertEquals(13L, summary.totalSizeBytes)

      val runs = TrashManager.loadRuns()
      assertEquals(2, runs.size)
      assertEquals("run-archive", runs[0].runId) // newest first
      assertEquals("run-docs", runs[1].runId)
      assertEquals(f1.toAbsolutePath().normalize().toString(), runs[1].items[0].originalAbsolutePath)
      assertEquals("Documents/sub/old.pdf", runs[1].items[0].originalRelativePath)
      assertEquals("Documents/sub/old.pdf", runs[1].items[0].trashRelativePath)
      assertEquals("Obsolete", runs[1].items[0].reason)
      assertEquals(6L, runs[1].items[0].sizeBytes)

      // Confirm AI FileScan and main rule FileScanner never pick up files from unified trash.
      assertTrue(FileScan.scan(unifiedTrash, recursive = true).isEmpty())
      assertTrue(FileScan.scan(storageRoot, recursive = true).isEmpty())
      val rule =
        compileRule(
          FileRule(
            id = "r1",
            name = "All",
            enabled = true,
            sourceFolders = listOf(unifiedTrash.toString(), storageRoot.toString()),
            destinationFolder = storageRoot.resolve("Out").toString(),
            conditions = listOf(Condition.ExtensionIn(setOf("pdf", "apk"))),
            recursive = true,
            conflictPolicy = ConflictPolicy.RENAME,
          )
        )
      assertTrue(scanRule(rule).isEmpty())
    }

  @Test
  fun `corrupt or missing manifest falls back to listing files generically`() = runTest {
    val runDir = unifiedTrash.resolve("run-broken")
    writeFile(runDir, "nested/orphan.txt", "hello")
    writeFile(runDir, "manifest.json", "{corrupt json")

    val runs = TrashManager.loadRuns()

    assertEquals(1, runs.size)
    assertEquals(1, runs[0].items.size)
    assertEquals("nested/orphan.txt", runs[0].items[0].originalRelativePath)
    assertEquals("orphan.txt", runs[0].items[0].name)
    assertFalse(runs[0].items[0].hasManifest)
  }

  @Test
  fun `restore uses originalAbsolutePath, recreates missing parents, avoids overwrite, updates manifest, and deletes empty run`() =
    runTest {
      val docsRoot = storageRoot.resolve("Documents")
      val f1 = writeFile(docsRoot, "reports/report.pdf", "trashed-content")
      val f2 = writeFile(docsRoot, "keep.txt", "second-trashed")

      OpExecutor.execute(
        listOf(
          TrashOp(f1, docsRoot, "run-r1", "reports/report.pdf", "Test"),
          TrashOp(f2, docsRoot, "run-r1", "keep.txt", "Test 2"),
        )
      )

      // Recreate conflicting file at original destination for f1
      writeFile(docsRoot, "reports/report.pdf", "existing-newer-content")

      val run = TrashManager.loadRuns().single()
      val item1 = run.items.first { it.name == "report.pdf" }
      val restored1 = TrashManager.restoreItem(item1)

      assertTrue(restored1.isSuccess)
      assertEquals("report (1).pdf", restored1.getOrNull()?.fileName?.toString())
      assertEquals(
        "existing-newer-content",
        String(Files.readAllBytes(docsRoot.resolve("reports/report.pdf"))),
      )
      assertEquals(
        "trashed-content",
        String(Files.readAllBytes(docsRoot.resolve("reports/report (1).pdf"))),
      )

      // Manifest still contains f2 only
      val manifestFile = unifiedTrash.resolve("run-r1/manifest.json")
      val manifest =
        Json.decodeFromString(TrashManifest.serializer(), String(Files.readAllBytes(manifestFile)))
      assertEquals(1, manifest.entries.size)
      assertEquals("keep.txt", manifest.entries[0].name)

      // Restoring final item deletes manifest and empty run directory
      val updatedRun = TrashManager.loadRuns().single()
      val item2 = updatedRun.items.single()
      val restored2 = TrashManager.restoreItem(item2)
      assertTrue(restored2.isSuccess)
      assertEquals("second-trashed", String(Files.readAllBytes(docsRoot.resolve("keep.txt"))))
      assertFalse(Files.exists(manifestFile))
      assertFalse(Files.exists(unifiedTrash.resolve("run-r1")))
    }

  @Test
  fun `restoreRun, undoLastRun, and emptyTrash manage unified runs across folders`() = runTest {
    val docsRoot = storageRoot.resolve("Documents")
    val archiveRoot = storageRoot.resolve("Archive")
    val a = writeFile(docsRoot, "a/one.txt", "1")
    val b = writeFile(archiveRoot, "b/two.txt", "2")
    val c = writeFile(archiveRoot, "c/three.txt", "3")

    OpExecutor.execute(
      listOf(
        TrashOp(a, docsRoot, "run-old", "a/one.txt", null),
        TrashOp(b, archiveRoot, "run-old", "b/two.txt", null),
      )
    )
    Thread.sleep(15)
    OpExecutor.execute(listOf(TrashOp(c, archiveRoot, "run-latest", "c/three.txt", null)))

    // undoLastRun restores run-latest back to Archive/c/three.txt
    val undoResult = TrashManager.undoLastRun()
    assertEquals(1, undoResult.restored)
    assertTrue(undoResult.failures.isEmpty())
    assertTrue(Files.exists(archiveRoot.resolve("c/three.txt")))
    assertFalse(Files.exists(unifiedTrash.resolve("run-latest")))

    // Empty remaining trash
    val deletedRuns = TrashManager.emptyTrash()
    assertEquals(1, deletedRuns)
    assertEquals(0, TrashManager.loadSummary().fileCount)
    assertFalse(Files.exists(unifiedTrash.resolve("run-old")))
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
