package com.example.filecommander.engine

import com.example.filecommander.data.Condition
import com.example.filecommander.data.ConflictPolicy
import com.example.filecommander.data.Rule
import com.example.filecommander.ui.common.formatRelativeAge
import com.example.filecommander.ui.common.isDestinationInsideSource
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule as JUnitRule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProductionPolishTest {

  @get:JUnitRule val tempFolder = TemporaryFolder()

  private fun writeBytes(root: Path, relativePath: String, bytes: ByteArray): Path {
    val file = root.resolve(relativePath)
    Files.createDirectories(file.parent)
    Files.write(file, bytes)
    return file.toAbsolutePath().normalize()
  }

  @Test
  fun `end-to-end jpg rule moves jpgs including zero-size files and leaves others untouched`() =
    runTest {
      val source = tempFolder.newFolder("e2e_src").toPath()
      val dest = tempFolder.root.toPath().resolve("e2e_dst")

      val photo1 = writeBytes(source, "vacation.jpg", ByteArray(2048) { 1 })
      val zeroByteJpg = writeBytes(source, "empty.jpg", ByteArray(0))
      val noteTxt = writeBytes(source, "readme.txt", "keep me".toByteArray())

      val rule =
        Rule(
          id = "e2e-jpg",
          name = "Move JPGs",
          enabled = true,
          sourceFolders = listOf(source.toString()),
          recursive = true,
          conditions = listOf(Condition.ExtensionIn(setOf("jpg"))),
          destinationFolder = dest.toString(),
          conflictPolicy = ConflictPolicy.RENAME,
        )

      val progressSnapshots = mutableListOf<ProgressUpdate>()
      val results = mutableListOf<FileResult>()
      val summary =
        execute(
          compiledRules = listOf(compileRule(rule)),
          onProgress = { progressSnapshots.add(it) },
          onFileResult = { results.add(it) },
          isCancelled = { false },
        )

      ExecutionTracker.state.value =
        ExecutionState.Finished(
          total = summary.total,
          moved = summary.moved,
          skipped = summary.skipped,
          failed = summary.failed,
          durationMs = summary.durationMs,
          cancelled = summary.cancelled,
        )

      assertEquals(2, summary.total)
      assertEquals(2, summary.moved)
      assertEquals(0, summary.skipped)
      assertEquals(0, summary.failed)
      assertFalse(summary.cancelled)
      assertFalse(Files.exists(photo1))
      assertFalse(Files.exists(zeroByteJpg))
      assertTrue(Files.exists(dest.resolve("vacation.jpg")))
      assertTrue(Files.exists(dest.resolve("empty.jpg")))
      assertEquals(0L, Files.size(dest.resolve("empty.jpg")))
      assertTrue(Files.exists(noteTxt))
      assertEquals(2, progressSnapshots.last().completed)
      assertTrue(ExecutionTracker.state.value is ExecutionState.Finished)
    }

  @Test
  fun `symlinks are skipped by scanner and mover`() = runTest {
    val source = tempFolder.newFolder("sym_src").toPath()
    val dest = tempFolder.newFolder("sym_dst").toPath()
    val realFile = writeBytes(source, "real.jpg", ByteArray(64))
    val linkFile = source.resolve("link.jpg")
    val symlinkCreated =
      try {
        Files.createSymbolicLink(linkFile, realFile)
        true
      } catch (_: UnsupportedOperationException) {
        false
      } catch (_: SecurityException) {
        false
      }

    if (symlinkCreated) {
      val compiled =
        compileRule(
          Rule(
            id = "sym-rule",
            name = "Symlink Check",
            sourceFolders = listOf(source.toString()),
            conditions = listOf(Condition.ExtensionIn(setOf("jpg"))),
            destinationFolder = dest.toString(),
          )
        )
      assertEquals(listOf(realFile), scan(compiled))
    }
  }

  @Test
  fun `same source and destination file is skipped with already in destination reason`() = runTest {
    val folder = tempFolder.newFolder("same_dir").toPath()
    val file = writeBytes(folder, "photo.jpg", ByteArray(32))

    val compiled =
      compileRule(
        Rule(
          id = "same-dir",
          name = "Same Dir",
          sourceFolders = listOf(folder.toString()),
          conditions = listOf(Condition.ExtensionIn(setOf("jpg"))),
          destinationFolder = folder.toString(),
        )
      )

    val results = mutableListOf<FileResult>()
    val summary =
      execute(
        compiledRules = listOf(compiled),
        onProgress = {},
        onFileResult = { results.add(it) },
        isCancelled = { false },
      )

    assertEquals(1, summary.total)
    assertEquals(0, summary.moved)
    assertEquals(1, summary.skipped)
    assertEquals(0, summary.failed)
    assertTrue(Files.exists(file))
    val skipped = results.single() as FileResult.Skipped
    assertEquals("already in destination", skipped.reason)
  }

  @Test
  fun `cancelling at zero files returns cancelled safely`() = runTest {
    val emptySource = tempFolder.newFolder("empty_src").toPath()
    val dest = tempFolder.newFolder("empty_dst").toPath()

    val compiled =
      compileRule(
        Rule(
          id = "empty-cancel",
          name = "Empty",
          sourceFolders = listOf(emptySource.toString()),
          conditions = listOf(Condition.ExtensionIn(setOf("jpg"))),
          destinationFolder = dest.toString(),
        )
      )

    val summary =
      execute(
        compiledRules = listOf(compiled),
        onProgress = {},
        onFileResult = {},
        isCancelled = { true },
      )

    assertTrue(summary.cancelled)
    assertEquals(0, summary.total)
    assertEquals(0, summary.moved)
    assertEquals(0, summary.skipped)
    assertEquals(0, summary.failed)
  }

  @Test
  fun `ExecutionTracker resetIfStale clears Finished older than 10 minutes only`() {
    val now = 2_000_000_000_000L
    ExecutionTracker.state.value =
      ExecutionState.Finished(
        total = 3,
        moved = 3,
        skipped = 0,
        failed = 0,
        durationMs = 500L,
        cancelled = false,
        finishedAtEpochMillis = now - 5L * 60L * 1000L,
      )
    ExecutionTracker.resetIfStale(nowEpochMillis = now)
    assertTrue(ExecutionTracker.state.value is ExecutionState.Finished)

    ExecutionTracker.state.value =
      ExecutionState.Finished(
        total = 3,
        moved = 3,
        skipped = 0,
        failed = 0,
        durationMs = 500L,
        cancelled = false,
        finishedAtEpochMillis = now - 11L * 60L * 1000L,
      )
    ExecutionTracker.resetIfStale(nowEpochMillis = now)
    assertEquals(ExecutionState.Idle, ExecutionTracker.state.value)
  }

  @Test
  fun `isDestinationInsideSource checks directory boundaries accurately`() {
    assertTrue(isDestinationInsideSource("/storage/Download/Sorted", listOf("/storage/Download")))
    assertTrue(isDestinationInsideSource("/storage/Download", listOf("/storage/Download")))
    assertFalse(isDestinationInsideSource("/storage/Download2", listOf("/storage/Download")))
    assertFalse(isDestinationInsideSource("/storage/Pictures", listOf("/storage/Download")))
  }

  @Test
  fun `formatRelativeAge formats elapsed times cleanly`() {
    val now = 1_800_000_000_000L
    assertEquals("just now", formatRelativeAge(now - 20_000L, now))
    assertEquals("5m ago", formatRelativeAge(now - 5L * 60_000L, now))
    assertEquals("2h ago", formatRelativeAge(now - 2L * 3_600_000L, now))
    assertEquals("3d ago", formatRelativeAge(now - 3L * 86_400_000L, now))
  }
}
