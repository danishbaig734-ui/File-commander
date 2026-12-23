package com.example.filecommander.engine.ops

import com.example.filecommander.ai.plan.Validator
import com.example.filecommander.data.ConflictPolicy
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * Executes [FileOp] batches (MOVE, RENAME, TRASH) safely on [Dispatchers.IO].
 *
 * Guarantees:
 * - Caches existing directory filenames per destination folder to avoid repeated stat calls.
 * - Uses ATOMIC_MOVE + REPLACE_EXISTING with a fallback to REPLACE_EXISTING only.
 * - Never deletes root or destination directories when pruning empty parents.
 * - Writes `manifest.json` for every touched trash run directory even when cancelled or failed.
 */
object OpExecutor {
  private const val MAX_CAPTURED_FAILURES = 100
  private val manifestJson = Json {
    prettyPrint = true
    encodeDefaults = true
  }

  suspend fun execute(
    ops: List<FileOp>,
    onProgress: (OpProgress) -> Unit = {},
    isCancelled: () -> Boolean = { false },
  ): OpSummary =
    withContext(Dispatchers.IO) {
      val startNanos = System.nanoTime()
      val total = ops.size

      var done = 0
      var moved = 0
      var renamed = 0
      var trashed = 0
      var skipped = 0
      var failed = 0
      var foldersDeleted = 0
      var cancelled = false
      val failures = mutableListOf<Pair<Path, String>>()

      val dirNameCache = mutableMapOf<Path, MutableSet<String>>()
      val trashManifestEntries =
        mutableMapOf<Path, Pair<TrashManifestHeader, MutableList<TrashManifestEntry>>>()

      // Protect all move destination dirs and trash dirs from empty-folder pruning.
      val protectedDirs = mutableSetOf<Path>()
      for (op in ops) {
        when (op) {
          is MoveOp -> protectedDirs.add(op.destDir.toAbsolutePath().normalize())
          is TrashOp -> {
            val rootNorm = op.root.toAbsolutePath().normalize()
            protectedDirs.add(rootNorm)
            protectedDirs.add(rootNorm.resolve(TRASH_DIR_NAME).normalize())
          }
          is RenameOp -> Unit
        }
      }

      fun recordFailure(source: Path, message: String) {
        failed++
        if (failures.size < MAX_CAPTURED_FAILURES) {
          failures.add(source to message)
        }
      }

      fun getCachedNames(dir: Path): MutableSet<String> =
        dirNameCache.getOrPut(dir) { readDirectoryNamesLowercase(dir) }

      try {
        for (op in ops) {
          if (isCancelled()) {
            cancelled = true
            break
          }

          val source = op.source.toAbsolutePath().normalize()
          val currentFileName = source.fileName?.toString().orEmpty()

          try {
            if (Files.isSymbolicLink(source)) {
              skipped++
            } else if (!Files.exists(source, LinkOption.NOFOLLOW_LINKS)) {
              skipped++
            } else if (Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
              skipped++
            } else {
              when (op) {
                is MoveOp -> {
                  val outcome =
                    executeMove(
                      op = op,
                      source = source,
                      getCachedNames = ::getCachedNames,
                      sourceCacheRemove = { parent, lower -> dirNameCache[parent]?.remove(lower) },
                    )
                  when (outcome) {
                    SingleOutcome.MOVED -> {
                      moved++
                      foldersDeleted +=
                        pruneEmptyParents(
                          startDir = source.parent,
                          stopBeforeRoot = op.root?.toAbsolutePath()?.normalize(),
                          protectedDirs = protectedDirs,
                        )
                    }
                    SingleOutcome.SKIPPED -> skipped++
                    is SingleOutcome.FAILED -> recordFailure(source, outcome.reason)
                  }
                }

                is RenameOp -> {
                  val outcome =
                    executeRename(
                      op = op,
                      source = source,
                      getCachedNames = ::getCachedNames,
                    )
                  when (outcome) {
                    SingleOutcome.MOVED -> renamed++
                    SingleOutcome.SKIPPED -> skipped++
                    is SingleOutcome.FAILED -> recordFailure(source, outcome.reason)
                  }
                }

                is TrashOp -> {
                  val outcome =
                    executeTrash(
                      op = op,
                      source = source,
                      getCachedNames = ::getCachedNames,
                      sourceCacheRemove = { parent, lower -> dirNameCache[parent]?.remove(lower) },
                      manifestMap = trashManifestEntries,
                    )
                  when (outcome) {
                    SingleOutcome.MOVED -> {
                      trashed++
                      foldersDeleted +=
                        pruneEmptyParents(
                          startDir = source.parent,
                          stopBeforeRoot = op.root.toAbsolutePath().normalize(),
                          protectedDirs = protectedDirs,
                        )
                    }
                    SingleOutcome.SKIPPED -> skipped++
                    is SingleOutcome.FAILED -> recordFailure(source, outcome.reason)
                  }
                }
              }
            }
          } catch (e: Exception) {
            recordFailure(source, e.message ?: "File operation failed")
          }

          done++
          onProgress(
            OpProgress(
              total = total,
              done = done,
              currentFile = currentFileName,
              moved = moved,
              renamed = renamed,
              trashed = trashed,
              skipped = skipped,
              failed = failed,
              foldersDeleted = foldersDeleted,
            )
          )
        }
      } finally {
        writeTrashManifests(trashManifestEntries)
      }

      val durationMs = ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(0L)
      OpSummary(
        total = total,
        moved = moved,
        renamed = renamed,
        trashed = trashed,
        skipped = skipped,
        failed = failed,
        foldersDeleted = foldersDeleted,
        cancelled = cancelled,
        durationMs = durationMs,
        failures = failures.toList(),
      )
    }

  private fun executeMove(
    op: MoveOp,
    source: Path,
    getCachedNames: (Path) -> MutableSet<String>,
    sourceCacheRemove: (Path, String) -> Unit,
  ): SingleOutcome {
    val destDir = op.destDir.toAbsolutePath().normalize()
    Files.createDirectories(destDir)

    val requestedTarget = destDir.resolve(op.finalName).normalize()
    if (source == requestedTarget) {
      return SingleOutcome.SKIPPED
    }

    val existingNames = getCachedNames(destDir)
    val sourceParent = source.parent?.toAbsolutePath()?.normalize()
    val sourceLower = source.fileName?.toString()?.lowercase(Locale.ROOT)
    val requestedLower = op.finalName.lowercase(Locale.ROOT)
    val isCaseOnlySameFile = sourceParent == destDir && sourceLower == requestedLower

    val finalName =
      if (isCaseOnlySameFile) {
        op.finalName
      } else {
        when (op.conflictPolicy) {
          ConflictPolicy.SKIP -> {
            if (requestedLower in existingNames || Files.exists(requestedTarget, LinkOption.NOFOLLOW_LINKS)) {
              return SingleOutcome.SKIPPED
            }
            op.finalName
          }
          ConflictPolicy.OVERWRITE -> op.finalName
          ConflictPolicy.RENAME -> resolveNonConflictingName(op.finalName, existingNames, destDir)
        }
      }

    val target = destDir.resolve(finalName).normalize()
    moveWithAtomicFallback(source, target)

    if (sourceParent == destDir && sourceLower != null) {
      existingNames.remove(sourceLower)
    } else if (sourceParent != null && sourceLower != null) {
      sourceCacheRemove(sourceParent, sourceLower)
    }
    existingNames.add(finalName.lowercase(Locale.ROOT))
    return SingleOutcome.MOVED
  }

  private fun executeRename(
    op: RenameOp,
    source: Path,
    getCachedNames: (Path) -> MutableSet<String>,
  ): SingleOutcome {
    val parentDir = source.parent?.toAbsolutePath()?.normalize()
      ?: return SingleOutcome.FAILED("Cannot determine parent folder")

    val currentName = source.fileName?.toString().orEmpty()
    if (currentName == op.finalName) {
      return SingleOutcome.SKIPPED
    }

    val existingNames = getCachedNames(parentDir)
    val currentLower = currentName.lowercase(Locale.ROOT)
    val requestedLower = op.finalName.lowercase(Locale.ROOT)

    val finalName =
      if (currentLower == requestedLower) {
        op.finalName
      } else {
        resolveNonConflictingName(op.finalName, existingNames, parentDir)
      }

    val target = parentDir.resolve(finalName).normalize()
    moveWithAtomicFallback(source, target)

    existingNames.remove(currentLower)
    existingNames.add(finalName.lowercase(Locale.ROOT))
    return SingleOutcome.MOVED
  }

  private fun executeTrash(
    op: TrashOp,
    source: Path,
    getCachedNames: (Path) -> MutableSet<String>,
    sourceCacheRemove: (Path, String) -> Unit,
    manifestMap: MutableMap<Path, Pair<TrashManifestHeader, MutableList<TrashManifestEntry>>>,
  ): SingleOutcome {
    val rootNorm = op.root.toAbsolutePath().normalize()
    val runDir = rootNorm.resolve(TRASH_DIR_NAME).resolve(op.runId).normalize()
    val safeRelative = op.relativePath.replace('\\', '/').trimStart('/')
    if (safeRelative.isEmpty()) {
      return SingleOutcome.FAILED("Invalid relative path for trash operation")
    }

    val requestedTarget = runDir.resolve(safeRelative).normalize()
    if (!requestedTarget.startsWith(runDir)) {
      return SingleOutcome.FAILED("Trash target escaped trash run directory")
    }

    val targetDir = requestedTarget.parent ?: return SingleOutcome.FAILED("Invalid trash target directory")
    Files.createDirectories(targetDir)

    val sizeBytes =
      try {
        Files.size(source)
      } catch (_: IOException) {
        0L
      }

    val existingNames = getCachedNames(targetDir)
    val requestedName = requestedTarget.fileName.toString()
    val finalName = resolveNonConflictingName(requestedName, existingNames, targetDir)
    val finalTarget = targetDir.resolve(finalName).normalize()

    moveWithAtomicFallback(source, finalTarget)
    existingNames.add(finalName.lowercase(Locale.ROOT))
    source.parent?.toAbsolutePath()?.normalize()?.let { sourceParent ->
      source.fileName?.toString()?.lowercase(Locale.ROOT)?.let { srcLower ->
        sourceCacheRemove(sourceParent, srcLower)
      }
    }

    val header =
      TrashManifestHeader(
        runId = op.runId,
        rootName = rootNorm.fileName?.toString().orEmpty(),
        createdAt = System.currentTimeMillis(),
      )
    val bucket = manifestMap.getOrPut(runDir) { header to mutableListOf() }
    bucket.second.add(
      TrashManifestEntry(
        originalRelativePath = safeRelative,
        name = finalName,
        size = sizeBytes,
        trashedAt = System.currentTimeMillis(),
        reason = op.reason,
      )
    )
    return SingleOutcome.MOVED
  }

  private fun moveWithAtomicFallback(source: Path, target: Path) {
    try {
      Files.move(
        source,
        target,
        StandardCopyOption.ATOMIC_MOVE,
        StandardCopyOption.REPLACE_EXISTING,
      )
    } catch (_: AtomicMoveNotSupportedException) {
      Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
    }
  }

  private fun resolveNonConflictingName(
    requestedName: String,
    existingLowercase: MutableSet<String>,
    dir: Path,
  ): String {
    val requestedLower = requestedName.lowercase(Locale.ROOT)
    if (requestedLower !in existingLowercase && !Files.exists(dir.resolve(requestedName), LinkOption.NOFOLLOW_LINKS)) {
      return requestedName
    }

    val (base, ext) = Validator.splitNameAndExtension(requestedName)
    var index = 1
    while (true) {
      val candidate = "$base ($index)$ext"
      val candidateLower = candidate.lowercase(Locale.ROOT)
      if (candidateLower !in existingLowercase && !Files.exists(dir.resolve(candidate), LinkOption.NOFOLLOW_LINKS)) {
        return candidate
      }
      index++
    }
  }

  private fun pruneEmptyParents(
    startDir: Path?,
    stopBeforeRoot: Path?,
    protectedDirs: Set<Path>,
  ): Int {
    if (startDir == null || stopBeforeRoot == null) return 0
    var deletedCount = 0
    var current: Path? = startDir.toAbsolutePath().normalize()

    while (current != null && current != stopBeforeRoot && current.startsWith(stopBeforeRoot)) {
      if (current in protectedDirs) break
      val isEmpty =
        try {
          Files.list(current).use { stream -> !stream.findFirst().isPresent }
        } catch (_: Exception) {
          false
        }
      if (!isEmpty) break

      val deleted =
        try {
          Files.deleteIfExists(current)
        } catch (_: DirectoryNotEmptyException) {
          false
        } catch (_: Exception) {
          false
        }
      if (!deleted) break
      deletedCount++
      current = current.parent?.toAbsolutePath()?.normalize()
    }
    return deletedCount
  }

  private fun writeTrashManifests(
    manifestMap: Map<Path, Pair<TrashManifestHeader, MutableList<TrashManifestEntry>>>
  ) {
    for ((runDir, pair) in manifestMap) {
      val (header, entries) = pair
      if (entries.isEmpty()) continue
      try {
        Files.createDirectories(runDir)
        val manifest =
          TrashManifest(
            runId = header.runId,
            rootName = header.rootName,
            createdAt = header.createdAt,
            entries = entries.toList(),
          )
        val encoded = manifestJson.encodeToString(TrashManifest.serializer(), manifest)
        val manifestFile = runDir.resolve("manifest.json")
        Files.write(manifestFile, encoded.toByteArray(Charsets.UTF_8))
      } catch (_: Exception) {
        // Best-effort manifest flush in finally block
      }
    }
  }

  private fun readDirectoryNamesLowercase(dir: Path): MutableSet<String> {
    val names = mutableSetOf<String>()
    try {
      Files.list(dir).use { stream ->
        stream.forEach { child ->
          child.fileName?.toString()?.lowercase(Locale.ROOT)?.let { names.add(it) }
        }
      }
    } catch (_: Exception) {
      // Directory may not exist yet or be unreadable
    }
    return names
  }

  private data class TrashManifestHeader(
    val runId: String,
    val rootName: String,
    val createdAt: Long,
  )

  private sealed interface SingleOutcome {
    data object MOVED : SingleOutcome

    data object SKIPPED : SingleOutcome

    data class FAILED(val reason: String) : SingleOutcome
  }
}
