package com.example.filecommander.engine

import com.example.filecommander.data.ConflictPolicy
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.CopyOption
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Snapshot of execution progress reported while [execute] processes files. */
data class ProgressUpdate(
  val total: Int,
  val completed: Int,
  val currentFile: String,
  val moved: Int,
  val skipped: Int,
  val failed: Int,
  val ruleName: String,
  val foldersDeleted: Int = 0,
)

/** Per-file outcome emitted by [execute]. */
sealed class FileResult {
  data class Moved(val source: Path, val destination: Path) : FileResult()

  data class Skipped(val source: Path, val reason: String) : FileResult()

  data class Failed(val source: Path, val error: String) : FileResult()
}

/** Final aggregate result returned by [execute]. */
data class ExecutionSummary(
  val total: Int,
  val moved: Int,
  val skipped: Int,
  val failed: Int,
  val durationMs: Long,
  val cancelled: Boolean,
  val foldersDeleted: Int = 0,
)

private data class PlannedRuleMoves(val rule: CompiledRule, val files: List<Path>)

private const val MEDIUM_SET_THRESHOLD = 500
private const val MEDIUM_SET_PROGRESS_BATCH = 50
private const val VERY_LARGE_SET_THRESHOLD = 10_000
private const val VERY_LARGE_SET_PROGRESS_BATCH = 25

/**
 * Executes a list of [CompiledRule]s on [Dispatchers.IO].
 *
 * Pre-scans all rules up front so [ProgressUpdate.total] is known before moving begins, caches
 * destination filenames in memory to avoid repeated `Files.exists()` stat calls, attempts atomic
 * moves with a cross-filesystem fallback, honors [ConflictPolicy], and checks [isCancelled] before
 * each file move.
 */
suspend fun execute(
  compiledRules: List<CompiledRule>,
  onProgress: (ProgressUpdate) -> Unit,
  onFileResult: (FileResult) -> Unit,
  isCancelled: () -> Boolean,
): ExecutionSummary =
  withContext(Dispatchers.IO) {
    val startNanos = System.nanoTime()

    // 1. Pre-scan all rules to establish the exact total file count up front.
    val plannedMoves = mutableListOf<PlannedRuleMoves>()
    for (rule in compiledRules) {
      if (isCancelled()) {
        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
        return@withContext ExecutionSummary(
          total = plannedMoves.sumOf { it.files.size },
          moved = 0,
          skipped = 0,
          failed = 0,
          durationMs = elapsedMs,
          cancelled = true,
        )
      }
      plannedMoves += PlannedRuleMoves(rule = rule, files = scan(rule))
    }

    val total = plannedMoves.sumOf { it.files.size }
    val progressBatchSize =
      when {
        total > VERY_LARGE_SET_THRESHOLD -> VERY_LARGE_SET_PROGRESS_BATCH
        total > MEDIUM_SET_THRESHOLD -> MEDIUM_SET_PROGRESS_BATCH
        else -> 1
      }

    var completed = 0
    var moved = 0
    var skipped = 0
    var failed = 0
    var foldersDeleted = 0
    var cancelled = false

    // Cache of destination folder -> lowercased filenames already present in that folder.
    val destinationNameCache = mutableMapOf<Path, MutableSet<String>>()

    fun emitProgress(currentFile: String, ruleName: String) {
      if (completed == total || completed % progressBatchSize == 0) {
        onProgress(
          ProgressUpdate(
            total = total,
            completed = completed,
            currentFile = currentFile,
            moved = moved,
            skipped = skipped,
            failed = failed,
            ruleName = ruleName,
            foldersDeleted = foldersDeleted,
          )
        )
      }
    }

    outer@ for (planned in plannedMoves) {
      val rule = planned.rule
      if (planned.files.isEmpty()) continue

      val destinationDir = rule.destinationFolder.toAbsolutePath().normalize()
      val existingNames =
        destinationNameCache[destinationDir]
          ?: run {
            try {
              Files.createDirectories(destinationDir)
              val names = readDirectoryNamesLowercase(destinationDir)
              destinationNameCache[destinationDir] = names
              names
            } catch (e: Exception) {
              val errorMsg = e.message ?: "Unable to prepare destination folder: $destinationDir"
              for (source in planned.files) {
                if (isCancelled()) {
                  cancelled = true
                  break@outer
                }
                failed++
                completed++
                onFileResult(FileResult.Failed(source = source, error = errorMsg))
                emitProgress(
                  currentFile = source.fileName?.toString().orEmpty(),
                  ruleName = rule.ruleName,
                )
              }
              continue@outer
            }
          }

      for (source in planned.files) {
        if (isCancelled()) {
          cancelled = true
          break@outer
        }

        val fallbackName = source.fileName?.toString().orEmpty()
        try {
          val normalizedSource = source.toAbsolutePath().normalize()
          val originalName = normalizedSource.fileName?.toString().orEmpty()

          if (Files.isSymbolicLink(normalizedSource)) {
            skipped++
            onFileResult(FileResult.Skipped(source = normalizedSource, reason = "symbolic link"))
            continue
          }

          val defaultTarget = destinationDir.resolve(originalName)

          if (normalizedSource == defaultTarget) {
            skipped++
            onFileResult(
              FileResult.Skipped(source = normalizedSource, reason = "already in destination")
            )
            continue
          }

          val originalKey = originalName.lowercase(Locale.ROOT)
          val target: Path =
            when (rule.conflictPolicy) {
              ConflictPolicy.SKIP -> {
                if (originalKey in existingNames) {
                  skipped++
                  onFileResult(
                    FileResult.Skipped(
                      source = normalizedSource,
                      reason = "Target file already exists",
                    )
                  )
                  continue
                }
                defaultTarget
              }

              ConflictPolicy.OVERWRITE -> defaultTarget

              ConflictPolicy.RENAME -> {
                val resolvedName = resolveUniqueFileName(originalName, existingNames)
                destinationDir.resolve(resolvedName)
              }
            }

          moveWithAtomicFallback(
            source = normalizedSource,
            target = target,
            replaceExisting = rule.conflictPolicy == ConflictPolicy.OVERWRITE,
          )
          val targetKey = target.fileName.toString().lowercase(Locale.ROOT)
          existingNames.add(targetKey)
          if (normalizedSource.parent == destinationDir) {
            existingNames.remove(originalKey)
          }
          moved++
          val sourceParent = normalizedSource.parent
          if (sourceParent != null && sourceParent != destinationDir) {
            val matchingRoot =
              rule.sourceFolders
                .map { it.toAbsolutePath().normalize() }
                .filter { normalizedSource.startsWith(it) }
                .maxByOrNull { it.nameCount }
            if (matchingRoot != null) {
              foldersDeleted += pruneEmptyParents(startDir = sourceParent, sourceRoot = matchingRoot)
            }
          }
          onFileResult(FileResult.Moved(source = normalizedSource, destination = target))
        } catch (e: Exception) {
          failed++
          onFileResult(
            FileResult.Failed(
              source = source,
              error = e.message ?: e::class.simpleName ?: "Move failed",
            )
          )
        } finally {
          completed++
          emitProgress(currentFile = fallbackName, ruleName = rule.ruleName)
        }
      }
    }

    val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
    ExecutionSummary(
      total = total,
      moved = moved,
      skipped = skipped,
      failed = failed,
      durationMs = elapsedMs,
      cancelled = cancelled,
      foldersDeleted = foldersDeleted,
    )
  }

/**
 * Deletes [startDir] and any now-empty ancestor directories strictly inside [sourceRoot].
 * Never deletes [sourceRoot] itself and never traverses outside [sourceRoot].
 */
fun pruneEmptyParents(startDir: Path, sourceRoot: Path): Int {
  val normalizedRoot = sourceRoot.toAbsolutePath().normalize()
  var current: Path? = startDir.toAbsolutePath().normalize()
  var deletedCount = 0

  while (current != null && current != normalizedRoot && current.startsWith(normalizedRoot)) {
    try {
      val isEmpty = Files.list(current).use { stream -> !stream.findAny().isPresent }
      if (!isEmpty) break
      if (Files.deleteIfExists(current)) {
        deletedCount++
      } else {
        break
      }
      current = current.parent
    } catch (_: DirectoryNotEmptyException) {
      break
    } catch (_: NoSuchFileException) {
      break
    } catch (_: AccessDeniedException) {
      break
    } catch (_: SecurityException) {
      break
    }
  }

  return deletedCount
}

private fun readDirectoryNamesLowercase(directory: Path): MutableSet<String> {
  val names = mutableSetOf<String>()
  Files.list(directory).use { stream ->
    val iterator = stream.iterator()
    while (iterator.hasNext()) {
      val name = iterator.next().fileName?.toString() ?: continue
      names.add(name.lowercase(Locale.ROOT))
    }
  }
  return names
}

private fun resolveUniqueFileName(originalName: String, existingNamesLowercase: Set<String>): String {
  if (originalName.lowercase(Locale.ROOT) !in existingNamesLowercase) {
    return originalName
  }

  val dotIndex = originalName.lastIndexOf('.')
  val hasExtension = dotIndex > 0
  val baseName = if (hasExtension) originalName.substring(0, dotIndex) else originalName
  val extension = if (hasExtension) originalName.substring(dotIndex) else ""

  var counter = 1
  while (true) {
    val candidate = "$baseName ($counter)$extension"
    if (candidate.lowercase(Locale.ROOT) !in existingNamesLowercase) {
      return candidate
    }
    counter++
  }
}

private fun moveWithAtomicFallback(source: Path, target: Path, replaceExisting: Boolean) {
  val atomicOptions =
    if (replaceExisting) {
      arrayOf<CopyOption>(StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } else {
      arrayOf<CopyOption>(StandardCopyOption.ATOMIC_MOVE)
    }

  try {
    Files.move(source, target, *atomicOptions)
  } catch (_: AtomicMoveNotSupportedException) {
    fallbackMove(source, target, replaceExisting)
  } catch (_: UnsupportedOperationException) {
    fallbackMove(source, target, replaceExisting)
  }
}

private fun fallbackMove(source: Path, target: Path, replaceExisting: Boolean) {
  if (replaceExisting) {
    Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
  } else {
    Files.move(source, target)
  }
}
