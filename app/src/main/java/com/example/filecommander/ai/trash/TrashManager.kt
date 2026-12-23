package com.example.filecommander.ai.trash

import android.os.Environment
import com.example.filecommander.ai.plan.Validator
import com.example.filecommander.engine.ops.TRASH_DIR_NAME
import com.example.filecommander.engine.ops.TrashManifest
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.util.Comparator
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

data class TrashItem(
  val runId: String,
  val runDir: Path,
  val trashedFile: Path,
  val originalAbsolutePath: String,
  val originalRelativePath: String,
  val trashRelativePath: String,
  val name: String,
  val sizeBytes: Long,
  val trashedAt: Long,
  val reason: String?,
  val hasManifest: Boolean,
) {
  val displayOriginalPath: String
    get() = originalRelativePath.ifBlank { originalAbsolutePath }
}

data class TrashRun(
  val runId: String,
  val runDir: Path,
  val createdAt: Long,
  val items: List<TrashItem>,
) {
  val fileCount: Int
    get() = items.size

  val totalSizeBytes: Long
    get() = items.sumOf { it.sizeBytes.coerceAtLeast(0L) }
}

data class TrashSummary(
  val fileCount: Int,
  val totalSizeBytes: Long,
)

data class RestoreResult(
  val restored: Int,
  val failures: List<Pair<String, String>>,
)

/** Returns the single unified global trash directory for the whole app. */
fun getUnifiedTrashRoot(): Path = TrashManager.getUnifiedTrashRoot()

/**
 * Pure Kotlin / NIO manager for the single unified trash root
 * (`<storageRoot>/.filecommander_trash/<runId>/`).
 *
 * Handles loading manifests (falling back gracefully when missing or corrupt), restoring files
 * back to their recorded `originalAbsolutePath` without overwriting existing destinations,
 * undoing the latest trash run, and recursively emptying all runs.
 */
object TrashManager {
  const val MANIFEST_FILE_NAME = "manifest.json"
  private val json = Json {
    ignoreUnknownKeys = true
    prettyPrint = true
    encodeDefaults = true
  }

  @Volatile private var testStorageRootOverride: Path? = null
  @Volatile private var testTrashRootOverride: Path? = null

  /** Returns the device external storage root (or test override in JVM unit tests). */
  fun getStorageRoot(): Path =
    testStorageRootOverride
      ?: com.example.filecommander.util.PathTokens.storageRoot()

  /**
   * Returns the unified global trash root:
   * `<externalStorageDirectory>/.filecommander_trash`.
   */
  fun getUnifiedTrashRoot(): Path =
    testTrashRootOverride
      ?: com.example.filecommander.util.PathTokens.unifiedTrashRoot()

  /** Safe variant that returns null if external storage root is unavailable in unit tests. */
  fun getStorageRootOrNull(): Path? =
    testStorageRootOverride
      ?: com.example.filecommander.util.PathTokens.storageRootOrNull()

  /** Safe variant that returns null if external storage root is unavailable in unit tests. */
  fun getUnifiedTrashRootOrNull(): Path? =
    testTrashRootOverride
      ?: com.example.filecommander.util.PathTokens.unifiedTrashRootOrNull()

  /** Overrides storage/trash roots for isolated unit tests. Pass null to restore defaults. */
  internal fun setRootsForTest(
    storageRoot: Path?,
    trashRoot: Path? = storageRoot?.toAbsolutePath()?.normalize()?.resolve(TRASH_DIR_NAME)?.normalize(),
  ) {
    testStorageRootOverride = storageRoot?.toAbsolutePath()?.normalize()
    testTrashRootOverride = trashRoot?.toAbsolutePath()?.normalize()
    com.example.filecommander.util.PathTokens.setStorageRootForTest(storageRoot)
  }

  /**
   * Computes a normalized `/` relative path from [storageRoot] to [path], or null if [path] is
   * outside [storageRoot] or cannot be relativized.
   */
  fun computeRelativeFromStorageRoot(
    path: Path,
    storageRoot: Path = getStorageRoot(),
  ): String? {
    val abs = path.toAbsolutePath().normalize()
    val rootNorm = storageRoot.toAbsolutePath().normalize()
    return try {
      if (abs.startsWith(rootNorm) && abs != rootNorm) {
        rootNorm
          .relativize(abs)
          .toString()
          .replace('\\', '/')
          .trimStart('/')
          .takeIf { it.isNotEmpty() }
      } else {
        null
      }
    } catch (_: IllegalArgumentException) {
      null
    }
  }

  suspend fun loadSummary(): TrashSummary =
    withContext(Dispatchers.IO) {
      val runs = loadRunsInternal()
      TrashSummary(
        fileCount = runs.sumOf { it.fileCount },
        totalSizeBytes = runs.sumOf { it.totalSizeBytes },
      )
    }

  suspend fun loadRuns(): List<TrashRun> =
    withContext(Dispatchers.IO) { loadRunsInternal() }

  suspend fun restoreItem(item: TrashItem): Result<Path> =
    withContext(Dispatchers.IO) {
      runCatching {
        val source = item.trashedFile.toAbsolutePath().normalize()
        if (!Files.exists(source, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(source)) {
          throw IOException("Trashed file no longer exists")
        }

        val requestedTarget = resolveRestoreTarget(item)
        val trashRoot = getUnifiedTrashRootOrNull()
        if (trashRoot != null && requestedTarget.startsWith(trashRoot)) {
          throw IOException("Restore target cannot be inside Trash")
        }

        val targetDir = requestedTarget.parent ?: throw IOException("Invalid original parent folder")
        Files.createDirectories(targetDir)

        val finalTarget = resolveNonConflictingTarget(targetDir, requestedTarget.fileName.toString())
        moveWithAtomicFallback(source, finalTarget)

        // Update manifest.json if present (remove restored entry or delete empty manifest).
        updateManifestAfterRestore(item)

        val runDir = item.runDir.toAbsolutePath().normalize()
        // If no trashed files remain in this run folder, remove manifest.json as well.
        if (!hasRemainingTrashedFiles(runDir)) {
          runCatching { Files.deleteIfExists(runDir.resolve(MANIFEST_FILE_NAME)) }
        }

        // Clean empty subdirectories inside the run folder up to and including runDir itself.
        pruneEmptyTrashDirs(startDir = source.parent, runDir = runDir)
        if (!hasRemainingTrashedFiles(runDir)) {
          pruneEmptyTrashDirs(startDir = runDir, runDir = runDir)
        }

        finalTarget
      }
    }

  suspend fun restoreRun(run: TrashRun): RestoreResult =
    withContext(Dispatchers.IO) {
      var restored = 0
      val failures = mutableListOf<Pair<String, String>>()
      for (item in run.items) {
        val result = restoreItem(item)
        result.fold(
          onSuccess = { restored++ },
          onFailure = { error ->
            val label = item.originalAbsolutePath.ifBlank { item.originalRelativePath }
            failures.add(label to (error.message ?: "Restore failed"))
          },
        )
      }
      RestoreResult(restored = restored, failures = failures)
    }

  /**
   * Restores all trashed files from the most recent run in the unified trash back to their
   * recorded original paths.
   */
  suspend fun undoLastRun(): RestoreResult =
    withContext(Dispatchers.IO) {
      val latestRun = loadRunsInternal().firstOrNull()
        ?: return@withContext RestoreResult(restored = 0, failures = emptyList())
      restoreRun(latestRun)
    }

  /**
   * Permanently deletes all run subdirectories (and stray files) inside [getUnifiedTrashRoot].
   * The unified trash root directory itself may remain empty.
   */
  suspend fun emptyTrash(): Int =
    withContext(Dispatchers.IO) {
      val trashDir = getUnifiedTrashRootOrNull() ?: return@withContext 0
      if (!Files.isDirectory(trashDir) || Files.isSymbolicLink(trashDir)) {
        return@withContext 0
      }

      var deletedRuns = 0
      val children =
        try {
          Files.list(trashDir).use { stream -> stream.toList() }
        } catch (_: Exception) {
          return@withContext 0
        }

      for (child in children) {
        if (Files.isSymbolicLink(child)) {
          runCatching { Files.deleteIfExists(child) }
          continue
        }
        if (!Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
          runCatching { Files.deleteIfExists(child) }
          continue
        }
        try {
          Files.walk(child).use { stream ->
            stream.sorted(Comparator.reverseOrder()).forEach { path ->
              try {
                Files.deleteIfExists(path)
              } catch (_: Exception) {
                // Best-effort recursive deletion
              }
            }
          }
          if (!Files.exists(child, LinkOption.NOFOLLOW_LINKS)) {
            deletedRuns++
          }
        } catch (_: Exception) {
          // Continue clearing other run directories
        }
      }

      deletedRuns
    }

  private fun resolveRestoreTarget(item: TrashItem): Path {
    val absRaw = item.originalAbsolutePath.trim()
    if (absRaw.isNotEmpty()) {
      return Paths.get(absRaw).toAbsolutePath().normalize()
    }

    val storageRoot =
      getStorageRootOrNull()
        ?: throw IOException("Original path is missing from trash entry")
    val safeRel =
      Validator.sanitizeDestRelative(storageRoot, item.originalRelativePath)
        ?: throw IOException("Invalid original relative path")
    val target = storageRoot.resolve(safeRel).normalize()
    if (!target.startsWith(storageRoot) || target == storageRoot) {
      throw IOException("Restore target escaped storage root")
    }
    return target
  }

  private fun loadRunsInternal(): List<TrashRun> {
    val trashDir = getUnifiedTrashRootOrNull() ?: return emptyList()
    if (!Files.isDirectory(trashDir) || Files.isSymbolicLink(trashDir)) {
      return emptyList()
    }

    val runDirs =
      try {
        Files.list(trashDir).use { stream ->
          stream.filter {
            Files.isDirectory(it, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(it)
          }.toList()
        }
      } catch (_: Exception) {
        return emptyList()
      }

    val runs = mutableListOf<TrashRun>()
    for (runDir in runDirs) {
      val run = loadSingleRun(runDir)
      if (run != null && run.items.isNotEmpty()) {
        runs.add(run)
      }
    }

    return runs.sortedByDescending { it.createdAt }
  }

  private fun loadSingleRun(runDir: Path): TrashRun? {
    val normRunDir = runDir.toAbsolutePath().normalize()
    val runId = normRunDir.fileName?.toString().orEmpty()
    val manifestFile = normRunDir.resolve(MANIFEST_FILE_NAME)
    val storageRoot = getStorageRootOrNull()

    val parsedManifest =
      if (Files.isRegularFile(manifestFile, LinkOption.NOFOLLOW_LINKS)) {
        runCatching {
          val raw = String(Files.readAllBytes(manifestFile), Charsets.UTF_8)
          json.decodeFromString(TrashManifest.serializer(), raw)
        }.getOrNull()
      } else {
        null
      }

    val items = mutableListOf<TrashItem>()
    val trackedFiles = mutableSetOf<Path>()

    if (parsedManifest != null) {
      for (entry in parsedManifest.entries) {
        val relPath = entry.originalRelativePath.replace('\\', '/').trimStart('/')
        val trashRel =
          entry.trashRelativePath
            .replace('\\', '/')
            .trimStart('/')
            .ifBlank {
              // Legacy fallback for manifests created before trashRelativePath was stored.
              val parentRel = relPath.substringBeforeLast('/', missingDelimiterValue = "")
              if (parentRel.isNotEmpty()) "$parentRel/${entry.name}" else entry.name
            }
        val actualFile = normRunDir.resolve(trashRel).normalize()
        if (!actualFile.startsWith(normRunDir) || actualFile == normRunDir) continue
        if (!Files.isRegularFile(actualFile, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(actualFile)) {
          continue
        }
        val size =
          try {
            Files.size(actualFile)
          } catch (_: Exception) {
            entry.size.coerceAtLeast(0L)
          }
        val origAbs =
          entry.originalAbsolutePath.trim().ifBlank {
            if (storageRoot != null && relPath.isNotEmpty()) {
              runCatching { storageRoot.resolve(relPath).normalize().toString() }.getOrDefault("")
            } else {
              ""
            }
          }
        trackedFiles.add(actualFile)
        items.add(
          TrashItem(
            runId = parsedManifest.runId.ifBlank { runId },
            runDir = normRunDir,
            trashedFile = actualFile,
            originalAbsolutePath = origAbs,
            originalRelativePath = relPath.ifBlank { trashRel },
            trashRelativePath = trashRel,
            name = entry.name.ifBlank { actualFile.fileName?.toString().orEmpty() },
            sizeBytes = size,
            trashedAt = entry.trashedAt,
            reason = entry.reason?.trim()?.takeIf { it.isNotEmpty() },
            hasManifest = true,
          )
        )
      }
    }

    // Fallback: include any untracked files (handles missing or corrupt manifest.json gracefully).
    try {
      Files.walk(normRunDir).use { stream ->
        stream
          .filter { path ->
            path != manifestFile &&
              !Files.isSymbolicLink(path) &&
              Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
          }
          .forEach { file ->
            val normFile = file.toAbsolutePath().normalize()
            if (normFile in trackedFiles) return@forEach
            val rel = normRunDir.relativize(normFile).toString().replace('\\', '/')
            val origAbs =
              storageRoot?.let { root ->
                runCatching { root.resolve(rel).normalize().toString() }.getOrNull()
              }.orEmpty()
            val size =
              try {
                Files.size(normFile)
              } catch (_: Exception) {
                0L
              }
            val modified =
              try {
                Files.getLastModifiedTime(normFile).toMillis()
              } catch (_: Exception) {
                0L
              }
            items.add(
              TrashItem(
                runId = runId,
                runDir = normRunDir,
                trashedFile = normFile,
                originalAbsolutePath = origAbs,
                originalRelativePath = rel,
                trashRelativePath = rel,
                name = normFile.fileName?.toString().orEmpty(),
                sizeBytes = size,
                trashedAt = modified,
                reason = null,
                hasManifest = false,
              )
            )
          }
      }
    } catch (_: Exception) {
      // Return whatever items were loaded
    }

    val createdAt =
      parsedManifest?.createdAt
        ?: items.maxOfOrNull { it.trashedAt }
        ?: try {
          Files.getLastModifiedTime(normRunDir).toMillis()
        } catch (_: Exception) {
          0L
        }

    return TrashRun(
      runId = parsedManifest?.runId?.ifBlank { runId } ?: runId,
      runDir = normRunDir,
      createdAt = createdAt,
      items = items.sortedBy { it.displayOriginalPath },
    )
  }

  private fun updateManifestAfterRestore(item: TrashItem) {
    val manifestFile = item.runDir.resolve(MANIFEST_FILE_NAME)
    if (!Files.isRegularFile(manifestFile, LinkOption.NOFOLLOW_LINKS)) return

    try {
      val raw = String(Files.readAllBytes(manifestFile), Charsets.UTF_8)
      val manifest = json.decodeFromString(TrashManifest.serializer(), raw)
      val itemTrashRel = item.trashRelativePath.replace('\\', '/').trimStart('/')
      val remaining =
        manifest.entries.filterNot { entry ->
          val entryTrashRel = entry.trashRelativePath.replace('\\', '/').trimStart('/')
          when {
            entryTrashRel.isNotEmpty() && itemTrashRel.isNotEmpty() ->
              entryTrashRel == itemTrashRel
            entry.originalAbsolutePath.isNotBlank() && item.originalAbsolutePath.isNotBlank() ->
              entry.originalAbsolutePath == item.originalAbsolutePath && entry.name == item.name
            else ->
              entry.originalRelativePath.replace('\\', '/').trimStart('/') == item.originalRelativePath &&
                entry.name == item.name
          }
        }
      if (remaining.isEmpty()) {
        Files.deleteIfExists(manifestFile)
      } else {
        val updated = manifest.copy(entries = remaining)
        Files.write(
          manifestFile,
          json.encodeToString(TrashManifest.serializer(), updated).toByteArray(Charsets.UTF_8),
        )
      }
    } catch (_: Exception) {
      // Corrupt manifest: leave untouched until run folder is empty
    }
  }

  private fun hasRemainingTrashedFiles(runDir: Path): Boolean {
    if (!Files.isDirectory(runDir, LinkOption.NOFOLLOW_LINKS)) return false
    val manifestFile = runDir.resolve(MANIFEST_FILE_NAME)
    return try {
      Files.walk(runDir).use { stream ->
        stream.anyMatch { path ->
          path != runDir &&
            path != manifestFile &&
            (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(path))
        }
      }
    } catch (_: Exception) {
      true
    }
  }

  private fun pruneEmptyTrashDirs(startDir: Path?, runDir: Path) {
    var current = startDir?.toAbsolutePath()?.normalize()
    while (current != null && current.startsWith(runDir)) {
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
        } catch (_: Exception) {
          false
        }
      if (!deleted || current == runDir) break
      current = current.parent?.toAbsolutePath()?.normalize()
    }
  }

  private fun resolveNonConflictingTarget(dir: Path, requestedName: String): Path {
    val candidate0 = dir.resolve(requestedName).normalize()
    if (!Files.exists(candidate0, LinkOption.NOFOLLOW_LINKS)) {
      return candidate0
    }
    val (base, ext) = Validator.splitNameAndExtension(requestedName)
    var index = 1
    while (true) {
      val candidate = dir.resolve("$base ($index)$ext").normalize()
      if (!Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
        return candidate
      }
      index++
    }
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

  fun formatBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
      safe >= gb -> String.format(Locale.US, "%.1f GB", safe / gb)
      safe >= mb -> {
        val value = safe / mb
        if (value >= 10.0) String.format(Locale.US, "%.0f MB", value)
        else String.format(Locale.US, "%.1f MB", value)
      }
      safe >= kb -> String.format(Locale.US, "%.0f KB", safe / kb)
      else -> "$safe B"
    }
  }
}
