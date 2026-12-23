package com.example.filecommander.engine.ops

import com.example.filecommander.ai.trash.TrashManager
import com.example.filecommander.data.ConflictPolicy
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

class OpExecutorTest {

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

  private fun createFile(base: Path, relative: String, content: String = "data"): Path {
    val file = base.resolve(relative)
    Files.createDirectories(file.parent)
    Files.write(file, content.toByteArray())
    return file
  }

  @Test
  fun `move creates dest dirs, applies rename, and resolves conflicts with (1)`() = runTest {
    val root = tempFolder.newFolder("Downloads").toPath()
    val destDir = root.resolve("Important/Marksheets")
    createFile(destDir, "Physics.pdf", "existing")
    val src1 = createFile(root, "inbox/img_1.pdf", "first")
    val src2 = createFile(root, "inbox/img_2.pdf", "second")

    val summary =
      OpExecutor.execute(
        ops =
          listOf(
            MoveOp(src1, destDir, "Physics.pdf", ConflictPolicy.RENAME, root = root),
            MoveOp(src2, destDir, "Physics.pdf", ConflictPolicy.RENAME, root = root),
          )
      )

    assertEquals(2, summary.moved)
    assertEquals(0, summary.failed)
    assertFalse(Files.exists(src1))
    assertFalse(Files.exists(src2))
    assertEquals("existing", String(Files.readAllBytes(destDir.resolve("Physics.pdf"))))
    assertEquals("first", String(Files.readAllBytes(destDir.resolve("Physics (1).pdf"))))
    assertEquals("second", String(Files.readAllBytes(destDir.resolve("Physics (2).pdf"))))

    // Empty parent folder "inbox" was pruned, but root and destDir remain intact.
    assertFalse(Files.exists(root.resolve("inbox")))
    assertTrue(Files.exists(root))
    assertTrue(Files.exists(destDir))
  }

  @Test
  fun `move skips when source equals target and respects SKIP and OVERWRITE`() = runTest {
    val root = tempFolder.newFolder("Policies").toPath()
    val same = createFile(root, "Docs/keep.pdf", "same")
    val srcSkip = createFile(root, "a.pdf", "new-skip")
    val existingSkip = createFile(root, "Docs/a.pdf", "old-skip")
    val srcOverwrite = createFile(root, "b.pdf", "new-overwrite")
    val existingOverwrite = createFile(root, "Docs/b.pdf", "old-overwrite")

    val summary =
      OpExecutor.execute(
        ops =
          listOf(
            MoveOp(same, root.resolve("Docs"), "keep.pdf", ConflictPolicy.RENAME, root = root),
            MoveOp(srcSkip, root.resolve("Docs"), "a.pdf", ConflictPolicy.SKIP, root = root),
            MoveOp(srcOverwrite, root.resolve("Docs"), "b.pdf", ConflictPolicy.OVERWRITE, root = root),
          )
      )

    assertEquals(1, summary.moved)
    assertEquals(2, summary.skipped)
    assertTrue(Files.exists(same))
    assertTrue(Files.exists(srcSkip))
    assertEquals("old-skip", String(Files.readAllBytes(existingSkip)))
    assertFalse(Files.exists(srcOverwrite))
    assertEquals("new-overwrite", String(Files.readAllBytes(existingOverwrite)))
  }

  @Test
  fun `rename in place resolves conflict without pruning parent`() = runTest {
    val root = tempFolder.newFolder("Rename").toPath()
    createFile(root, "sub/Report.pdf", "existing")
    val src = createFile(root, "sub/raw_123.pdf", "renamed")

    val summary = OpExecutor.execute(listOf(RenameOp(src, "Report.pdf")))

    assertEquals(1, summary.renamed)
    assertEquals(0, summary.foldersDeleted)
    assertFalse(Files.exists(src))
    assertEquals("renamed", String(Files.readAllBytes(root.resolve("sub/Report (1).pdf"))))
    assertTrue(Files.exists(root.resolve("sub")))
  }

  @Test
  fun `trash preserves relative paths from storage root, writes full manifest json, and prunes empty parents up to root`() =
    runTest {
      val root = storageRoot.resolve("TrashSource")
      Files.createDirectories(root)
      val runId = "run-abc"
      val file1 = createFile(root, "deep/old/junk.tmp", "12345")
      val file2 = createFile(root, "dup.apk", "abcdef")

      val summary =
        OpExecutor.execute(
          ops =
            listOf(
              TrashOp(file1, root, runId, "deep/old/junk.tmp", "Temp file"),
              TrashOp(file2, root, runId, "dup.apk", "Old installer"),
            )
        )

      assertEquals(2, summary.trashed)
      assertEquals(2, summary.foldersDeleted) // deep/old and deep pruned
      assertTrue(Files.exists(root))
      assertFalse(Files.exists(root.resolve("deep")))
      assertFalse(Files.exists(root.resolve(TRASH_DIR_NAME)))

      val runDir = unifiedTrash.resolve(runId)
      assertEquals("12345", String(Files.readAllBytes(runDir.resolve("TrashSource/deep/old/junk.tmp"))))
      assertEquals("abcdef", String(Files.readAllBytes(runDir.resolve("TrashSource/dup.apk"))))

      val manifestText = String(Files.readAllBytes(runDir.resolve("manifest.json")))
      val manifest = Json.decodeFromString(TrashManifest.serializer(), manifestText)
      assertEquals(runId, manifest.runId)
      assertEquals(2, manifest.entries.size)
      assertEquals(file1.toAbsolutePath().normalize().toString(), manifest.entries[0].originalAbsolutePath)
      assertEquals("TrashSource/deep/old/junk.tmp", manifest.entries[0].originalRelativePath)
      assertEquals("TrashSource/deep/old/junk.tmp", manifest.entries[0].trashRelativePath)
      assertEquals("junk.tmp", manifest.entries[0].name)
      assertEquals(5L, manifest.entries[0].size)
      assertEquals("Temp file", manifest.entries[0].reason)
      assertEquals("TrashSource/dup.apk", manifest.entries[1].originalRelativePath)
    }

  @Test
  fun `trash falls back to fileName outside storage root and resolves same-run conflict rename`() =
    runTest {
      val extA = tempFolder.newFolder("ExternalA").toPath()
      val extB = tempFolder.newFolder("ExternalB").toPath()
      val f1 = createFile(extA, "same.txt", "first")
      val f2 = createFile(extB, "same.txt", "second")
      val runId = "run-conflict"

      val summary =
        OpExecutor.execute(
          ops =
            listOf(
              TrashOp(f1, extA, runId, "same.txt", "Dup A"),
              TrashOp(f2, extB, runId, "same.txt", "Dup B"),
            )
        )

      assertEquals(2, summary.trashed)
      val runDir = unifiedTrash.resolve(runId)
      assertEquals("first", String(Files.readAllBytes(runDir.resolve("same.txt"))))
      assertEquals("second", String(Files.readAllBytes(runDir.resolve("same (1).txt"))))

      val manifest =
        Json.decodeFromString(
          TrashManifest.serializer(),
          String(Files.readAllBytes(runDir.resolve("manifest.json"))),
        )
      assertEquals("same.txt", manifest.entries[0].trashRelativePath)
      assertEquals("same (1).txt", manifest.entries[1].trashRelativePath)
      assertEquals(f1.toAbsolutePath().normalize().toString(), manifest.entries[0].originalAbsolutePath)
      assertEquals(f2.toAbsolutePath().normalize().toString(), manifest.entries[1].originalAbsolutePath)
    }

  @Test
  fun `cancel midway leaves processed files in place and still writes manifest json`() = runTest {
    val root = storageRoot.resolve("CancelTrash")
    Files.createDirectories(root)
    val runId = "run-cancel"
    val f1 = createFile(root, "f1.tmp", "one")
    val f2 = createFile(root, "f2.tmp", "two")
    val f3 = createFile(root, "f3.tmp", "three")

    var processed = 0
    val summary =
      OpExecutor.execute(
        ops =
          listOf(
            TrashOp(f1, root, runId, "f1.tmp", "Trash 1"),
            TrashOp(f2, root, runId, "f2.tmp", "Trash 2"),
            TrashOp(f3, root, runId, "f3.tmp", "Trash 3"),
          ),
        onProgress = { progress -> processed = progress.done },
        isCancelled = { processed >= 1 },
      )

    assertTrue(summary.cancelled)
    assertEquals(1, summary.trashed)
    assertFalse(Files.exists(f1))
    assertTrue(Files.exists(f2))
    assertTrue(Files.exists(f3))

    val manifestFile = unifiedTrash.resolve(runId).resolve("manifest.json")
    assertTrue(Files.exists(manifestFile))
    val manifest = Json.decodeFromString(TrashManifest.serializer(), String(Files.readAllBytes(manifestFile)))
    assertEquals(1, manifest.entries.size)
    assertEquals("CancelTrash/f1.tmp", manifest.entries[0].originalRelativePath)
  }

  @Test
  fun `empty parent pruning stops before root and skips missing files and symlinks`() = runTest {
    val root = tempFolder.newFolder("NestedPrune").toPath()
    val deepFile = createFile(root, "a/b/c/file.txt", "hello")
    val keepSibling = createFile(root, "a/keep.txt", "stay")
    val missing = root.resolve("does_not_exist.txt")

    val summary =
      OpExecutor.execute(
        ops =
          listOf(
            MoveOp(deepFile, root.resolve("Dest"), "file.txt", ConflictPolicy.RENAME, root = root),
            MoveOp(missing, root.resolve("Dest"), "missing.txt", ConflictPolicy.RENAME, root = root),
          )
      )

    assertEquals(1, summary.moved)
    assertEquals(1, summary.skipped)
    assertEquals(2, summary.foldersDeleted) // a/b/c and a/b removed; "a" kept because of keep.txt
    assertFalse(Files.exists(root.resolve("a/b")))
    assertTrue(Files.exists(root.resolve("a")))
    assertTrue(Files.exists(keepSibling))
    assertTrue(Files.exists(root))
  }
}
