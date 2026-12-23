package com.example.filecommander.engine

import com.example.filecommander.data.Condition
import com.example.filecommander.data.ConflictPolicy
import com.example.filecommander.data.Rule
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule as JUnitRule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileMoverTest {

  @get:JUnitRule val tempFolder = TemporaryFolder()

  private fun writeText(root: Path, relativePath: String, content: String): Path {
    val path = root.resolve(relativePath)
    Files.createDirectories(path.parent)
    Files.writeString(path, content)
    return path.toAbsolutePath().normalize()
  }

  @Test
  fun `moves two files and reports accurate summary and progress`() = runTest {
    val source = tempFolder.newFolder("src_move").toPath()
    val dest = tempFolder.root.toPath().resolve("dst_move_missing")

    val fileA = writeText(source, "a.pdf", "alpha")
    val fileB = writeText(source, "nested/b.pdf", "beta")

    val rule =
      compileRule(
        Rule(
          id = "move-pdfs",
          name = "Move PDFs",
          sourceFolders = listOf(source.toString()),
          recursive = true,
          conditions = listOf(Condition.ExtensionIn(setOf("pdf"))),
          destinationFolder = dest.toString(),
          conflictPolicy = ConflictPolicy.RENAME,
        )
      )

    val progressEvents = mutableListOf<ProgressUpdate>()
    val results = mutableListOf<FileResult>()

    val summary =
      execute(
        compiledRules = listOf(rule),
        onProgress = { progressEvents.add(it) },
        onFileResult = { results.add(it) },
        isCancelled = { false },
      )

    assertEquals(2, summary.total)
    assertEquals(2, summary.moved)
    assertEquals(0, summary.skipped)
    assertEquals(0, summary.failed)
    assertFalse(summary.cancelled)

    assertFalse(Files.exists(fileA))
    assertFalse(Files.exists(fileB))
    assertEquals("alpha", Files.readString(dest.resolve("a.pdf")))
    assertEquals("beta", Files.readString(dest.resolve("b.pdf")))
    assertEquals(2, results.filterIsInstance<FileResult.Moved>().size)
    assertEquals(2, progressEvents.size)
    assertEquals(2, progressEvents.last().completed)
    assertEquals(2, progressEvents.last().total)
  }

  @Test
  fun `conflicting file with SKIP leaves both source and destination intact`() = runTest {
    val source = tempFolder.newFolder("src_skip").toPath()
    val dest = tempFolder.newFolder("dst_skip").toPath()

    val srcFile = writeText(source, "report.pdf", "new-version")
    val dstFile = writeText(dest, "report.pdf", "existing-version")

    val rule =
      compileRule(
        Rule(
          id = "skip-rule",
          name = "Skip Conflicts",
          sourceFolders = listOf(source.toString()),
          conditions = listOf(Condition.ExtensionIn(setOf("pdf"))),
          destinationFolder = dest.toString(),
          conflictPolicy = ConflictPolicy.SKIP,
        )
      )

    val results = mutableListOf<FileResult>()
    val summary =
      execute(
        compiledRules = listOf(rule),
        onProgress = {},
        onFileResult = { results.add(it) },
        isCancelled = { false },
      )

    assertEquals(1, summary.total)
    assertEquals(0, summary.moved)
    assertEquals(1, summary.skipped)
    assertEquals(0, summary.failed)
    assertFalse(summary.cancelled)

    assertEquals("new-version", Files.readString(srcFile))
    assertEquals("existing-version", Files.readString(dstFile))
    assertTrue(results.single() is FileResult.Skipped)
  }

  @Test
  fun `conflicting file with RENAME produces numbered copies`() = runTest {
    val source = tempFolder.newFolder("src_rename").toPath()
    val dest = tempFolder.newFolder("dst_rename").toPath()

    val firstSrc = writeText(source, "dir1/name.ext", "copy-1")
    val secondSrc = writeText(source, "dir2/name.ext", "copy-2")
    val existing = writeText(dest, "name.ext", "original")

    val rule =
      compileRule(
        Rule(
          id = "rename-rule",
          name = "Rename Conflicts",
          sourceFolders = listOf(source.toString()),
          recursive = true,
          conditions = listOf(Condition.ExtensionIn(setOf("ext"))),
          destinationFolder = dest.toString(),
          conflictPolicy = ConflictPolicy.RENAME,
        )
      )

    val results = mutableListOf<FileResult>()
    val summary =
      execute(
        compiledRules = listOf(rule),
        onProgress = {},
        onFileResult = { results.add(it) },
        isCancelled = { false },
      )

    assertEquals(2, summary.total)
    assertEquals(2, summary.moved)
    assertEquals(0, summary.skipped)
    assertEquals(0, summary.failed)

    assertFalse(Files.exists(firstSrc))
    assertFalse(Files.exists(secondSrc))
    assertEquals("original", Files.readString(existing))
    assertEquals("copy-1", Files.readString(dest.resolve("name (1).ext")))
    assertEquals("copy-2", Files.readString(dest.resolve("name (2).ext")))
    assertEquals(2, results.filterIsInstance<FileResult.Moved>().size)
  }

  @Test
  fun `conflicting file with OVERWRITE replaces destination contents`() = runTest {
    val source = tempFolder.newFolder("src_overwrite").toPath()
    val dest = tempFolder.newFolder("dst_overwrite").toPath()

    val srcFile = writeText(source, "data.txt", "fresh")
    val dstFile = writeText(dest, "data.txt", "stale")

    val rule =
      compileRule(
        Rule(
          id = "overwrite-rule",
          name = "Overwrite Conflicts",
          sourceFolders = listOf(source.toString()),
          conditions = listOf(Condition.ExtensionIn(setOf("txt"))),
          destinationFolder = dest.toString(),
          conflictPolicy = ConflictPolicy.OVERWRITE,
        )
      )

    val summary =
      execute(
        compiledRules = listOf(rule),
        onProgress = {},
        onFileResult = {},
        isCancelled = { false },
      )

    assertEquals(1, summary.moved)
    assertFalse(Files.exists(srcFile))
    assertEquals("fresh", Files.readString(dstFile))
  }

  @Test
  fun `cancelling midway stops execution and returns partial counts`() = runTest {
    val source = tempFolder.newFolder("src_cancel").toPath()
    val dest = tempFolder.newFolder("dst_cancel").toPath()

    val file1 = writeText(source, "1.txt", "one")
    val file2 = writeText(source, "2.txt", "two")
    val file3 = writeText(source, "3.txt", "three")

    val rule =
      compileRule(
        Rule(
          id = "cancel-rule",
          name = "Cancel Test",
          sourceFolders = listOf(source.toString()),
          conditions = listOf(Condition.ExtensionIn(setOf("txt"))),
          destinationFolder = dest.toString(),
        )
      )

    var movedCount = 0
    val summary =
      execute(
        compiledRules = listOf(rule),
        onProgress = {},
        onFileResult = { result ->
          if (result is FileResult.Moved) movedCount++
        },
        isCancelled = { movedCount >= 1 },
      )

    assertTrue(summary.cancelled)
    assertEquals(3, summary.total)
    assertEquals(1, summary.moved)
    assertEquals(0, summary.skipped)
    assertEquals(0, summary.failed)

    assertFalse(Files.exists(file1))
    assertTrue(Files.exists(dest.resolve("1.txt")))
    assertTrue(Files.exists(file2))
    assertTrue(Files.exists(file3))
  }

  @Test
  fun `moving last file from nested folders prunes empty parents up to but not including sourceRoot`() =
    runTest {
      val source = tempFolder.newFolder("Download").toPath()
      val dest = tempFolder.newFolder("Archive").toPath()
      val untouchedEmpty = source.resolve("PreExistingEmpty")
      Files.createDirectories(untouchedEmpty)

      val file = writeText(source, "Photos/2024/a.jpg", "photo")
      val nested2024 = file.parent
      val nestedPhotos = nested2024.parent

      val rule =
        compileRule(
          Rule(
            id = "prune-rule",
            name = "Move Photos",
            sourceFolders = listOf(source.toString()),
            recursive = true,
            conditions = listOf(Condition.ExtensionIn(setOf("jpg"))),
            destinationFolder = dest.toString(),
            conflictPolicy = ConflictPolicy.RENAME,
          )
        )

      val progressEvents = mutableListOf<ProgressUpdate>()
      val summary =
        execute(
          compiledRules = listOf(rule),
          onProgress = { progressEvents.add(it) },
          onFileResult = {},
          isCancelled = { false },
        )

      assertEquals(1, summary.moved)
      assertEquals(2, summary.foldersDeleted)
      assertEquals(2, progressEvents.last().foldersDeleted)
      assertFalse(Files.exists(nested2024))
      assertFalse(Files.exists(nestedPhotos))
      assertTrue(Files.exists(source))
      assertTrue(Files.exists(dest))
      assertTrue(Files.exists(untouchedEmpty))
    }

  @Test
  fun `pruning stops when parent still contains another file or subfolder`() = runTest {
    val source = tempFolder.newFolder("src_keep").toPath()
    val dest = tempFolder.newFolder("dst_keep").toPath()

    val movedFile = writeText(source, "Photos/2024/a.jpg", "photo")
    val siblingFile = writeText(source, "Photos/keep.txt", "stay")
    val folder2024 = movedFile.parent
    val folderPhotos = folder2024.parent

    val rule =
      compileRule(
        Rule(
          id = "prune-stop",
          name = "Move JPG only",
          sourceFolders = listOf(source.toString()),
          recursive = true,
          conditions = listOf(Condition.ExtensionIn(setOf("jpg"))),
          destinationFolder = dest.toString(),
        )
      )

    val summary =
      execute(
        compiledRules = listOf(rule),
        onProgress = {},
        onFileResult = {},
        isCancelled = { false },
      )

    assertEquals(1, summary.moved)
    assertEquals(1, summary.foldersDeleted)
    assertFalse(Files.exists(folder2024))
    assertTrue(Files.exists(folderPhotos))
    assertTrue(Files.exists(siblingFile))
  }

  @Test
  fun `pruneEmptyParents never deletes sourceRoot or directories outside sourceRoot`() {
    val root = tempFolder.newFolder("root_guard").toPath()
    val outside = tempFolder.newFolder("outside_dir").toPath()

    assertEquals(0, pruneEmptyParents(startDir = root, sourceRoot = root))
    assertTrue(Files.exists(root))

    assertEquals(0, pruneEmptyParents(startDir = outside, sourceRoot = root))
    assertTrue(Files.exists(outside))
  }
}
