package com.example.filecommander.ai.trash

import com.example.filecommander.ai.plan.Validator
import com.example.filecommander.engine.ops.TRASH_DIR_NAME
import com.example.filecommander.engine.ops.TrashManifest
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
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
  val originalRelativePath: String,
  val name: String,
  val sizeBytes: Long,
  val trashedAt: Long,
  val reason: String?,
  val hasManifest: Boolean,
)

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

/**
 * Pure Kotlin / NIO manager for `<root>/.filecommander_trash/<runId>/`.
 *
 * Handles loading manifests (falling back gracefully when missing or corrupt), restoring files
 * without overwriting existing destinations or pruning parents, and recursively emptying runs.
 */
object TrashManager {
  private const val MANIFEST_FILE_NAME = "manifest.json"
  private val json = Json {
    ignoreUnknownKeys = true
    prettyPrint = true
    encodeDefaults = true
  }

  fun trashRoot(root: Path): Path =
    root.toAbsolutePath().normalize().resolve(TRASH_DIR_NAME).normalize()

  suspend fun loadSummary(root: Path): TrashSummary =
    withContext(Dispatchers.IO) {
      val runs = loadRunsInternal(root)
      TrashSummary(
        fileCount = runs.sumOf { it.fileCount },
        totalSizeBytes = runs.sumOf { it.totalSizeBytes },
      )
    }

  suspend fun loadRuns(root: Path): List<TrashRun> =
    withContext(Dispatchers.IO) { loadRunsInternal(root) }

  suspend fun restoreItem(root: Path, item: TrashItem): Result<Path> =
    withContext(Dispatchers.IO) {
      runCatching {
        val rootNorm = root.toAbsolutePath().normalize()
        val source = item.trashedFile.toAbsolutePath().normalize()
        if (!Files.exists(source, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(source)) {
          throw IOException("Trashed file no longer exists")
        }

        val safeRel =
          Validator.sanitizeDestRelative(rootNorm, item.originalRelativePath)
            ?: throw IOException("Invalid original relative path")
        val requestedTarget = rootNorm.resolve(safeRel).normalize()
        if (!requestedTarget.startsWith(rootNorm) || requestedTarget == rootNorm) {
          throw IOException("Restore target escaped root folder")
        }

        val targetDir = requestedTarget.parent ?: rootNorm
        Files.createDirectories(targetDir)

        val finalTarget = resolveNonConflictingTarget(targetDir, requestedTarget.fileName.toString())
        moveWithAtomicFallback(source, finalTarget)

        // Update manifest.json if present (remove restored entry or delete empty manifest).
        updateManifestAfterRestore(item)

        // Clean empty subdirectories inside the run folder up to and including runDir itself.
        pruneEmptyTrashDirs(startDir = source.parent, runDir = item.runDir.toAbsolutePath().normalize())

        finalTarget
      }
    }

  suspend fun restoreRun(root: Path, run: TrashRun): RestoreResult =
    withContext(Dispatchers.IO) {
      var restored = 0
      val failures = mutableListOf<Pair<String, String>>()
      for (item in run.items) {
        val result = restoreItem(root, item)
        result.fold(
          onSuccess = { restored++ },
          onFailure = { error ->
            failures.add(item.originalRelativePath to (error.message ?: "Restore failed"))
          },
        )
      }
      RestoreResult(restored = restored, failures = failures)
    }

  /**
   * Recursively deletes all run subdirectories under `<root>/.filecommander_trash`.
   * The trash root directory itself may remain empty.
   */
  suspend fun emptyTrash(root: Path): Int =
    withContext(Dispatchers.IO) {
      val trashDir = trashRoot(root)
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
        if (Files.isSymbolicLink(child) || !Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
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

  private fun loadRunsInternal(root: Path): List<TrashRun> {
    val trashDir = trashRoot(root)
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
        val parentRel = relPath.substringBeforeLast('/', missingDelimiterValue = "")
        val actualFile =
          if (parentRel.isNotEmpty()) {
            normRunDir.resolve(parentRel).resolve(entry.name).normalize()
          } else {
            normRunDir.resolve(entry.name).normalize()
          }
        if (!actualFile.startsWith(normRunDir)) continue
        if (!Files.isRegularFile(actualFile, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(actualFile)) {
          continue
        }
        val size =
          try {
            Files.size(actualFile)
          } catch (_: Exception) {
            entry.size.coerceAtLeast(0L)
          }
        trackedFiles.add(actualFile)
        items.add(
          TrashItem(
            runId = parsedManifest.runId.ifBlank { runId },
            runDir = normRunDir,
            trashedFile = actualFile,
            originalRelativePath = relPath,
            name = entry.name,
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
                originalRelativePath = rel,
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
      items = items.sortedBy { it.originalRelativePath },
    )
  }

  private fun updateManifestAfterRestore(item: TrashItem) {
    val manifestFile = item.runDir.resolve(MANIFEST_FILE_NAME)
    if (!Files.isRegularFile(manifestFile, LinkOption.NOFOLLOW_LINKS)) return

    try {
      val raw = String(Files.readAllBytes(manifestFile), Charsets.UTF_8)
      val manifest = json.decodeFromString(TrashManifest.serializer(), raw)
      val remaining =
        manifest.entries.filterNot { entry ->
          entry.originalRelativePath.replace('\\', '/').trimStart('/') == item.originalRelativePath &&
            entry.name == item.name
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
      // Corrupt manifest: leave untouched rather than losing metadata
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
