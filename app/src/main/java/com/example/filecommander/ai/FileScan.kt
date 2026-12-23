package com.example.filecommander.ai

import com.example.filecommander.ai.trash.TrashManager
import com.example.filecommander.engine.ops.TRASH_DIR_NAME as GLOBAL_TRASH_DIR_NAME
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** Metadata describing a single scanned file inside a target root directory. */
data class FileEntry(
  val id: Int,
  val path: Path,
  val relativePath: String,
  val sizeBytes: Long,
  val modifiedMillis: Long,
)

/**
 * Pure Kotlin / NIO file scanner for AI Organize planning.
 *
 * Skips hidden entries (names starting with `.`), symlinks, and the `.filecommander_trash`
 * directory. Per-entry read errors are skipped gracefully.
 */
object FileScan {
  const val TRASH_DIR_NAME = GLOBAL_TRASH_DIR_NAME

  fun scan(
    root: Path,
    recursive: Boolean,
    onProgress: (Int) -> Unit = {},
  ): List<FileEntry> {
    if (!safeIsDirectory(root) || safeIsSymbolicLink(root)) {
      return emptyList()
    }

    val normalizedRoot = root.toAbsolutePath().normalize()
    val unifiedTrashRoot = TrashManager.getUnifiedTrashRootOrNull()
    if (isInsideUnifiedTrash(normalizedRoot, unifiedTrashRoot)) {
      return emptyList()
    }

    val rawEntries = mutableListOf<FileEntry>()
    val maxDepth = if (recursive) Int.MAX_VALUE else 1

    try {
      Files.walkFileTree(
        root,
        emptySet(),
        maxDepth,
        object : SimpleFileVisitor<Path>() {
          override fun preVisitDirectory(
            dir: Path,
            attrs: BasicFileAttributes,
          ): FileVisitResult {
            if (dir == root) {
              return FileVisitResult.CONTINUE
            }
            val name = dir.fileName?.toString().orEmpty()
            return if (
              isInsideUnifiedTrash(dir, unifiedTrashRoot) ||
                shouldSkipName(name) ||
                attrs.isSymbolicLink ||
                safeIsSymbolicLink(dir)
            ) {
              FileVisitResult.SKIP_SUBTREE
            } else {
              FileVisitResult.CONTINUE
            }
          }

          override fun visitFile(
            file: Path,
            attrs: BasicFileAttributes,
          ): FileVisitResult {
            try {
              val name = file.fileName?.toString().orEmpty()
              if (
                isInsideUnifiedTrash(file, unifiedTrashRoot) ||
                  shouldSkipName(name) ||
                  attrs.isSymbolicLink ||
                  safeIsSymbolicLink(file)
              ) {
                return FileVisitResult.CONTINUE
              }
              if (!attrs.isRegularFile) {
                return FileVisitResult.CONTINUE
              }
              val relative = root.relativize(file).toString().replace('\\', '/')
              if (relative.isEmpty()) {
                return FileVisitResult.CONTINUE
              }
              val sizeBytes = attrs.size().coerceAtLeast(0L)
              val modifiedMillis = attrs.lastModifiedTime().toMillis()
              rawEntries.add(
                FileEntry(
                  id = 0,
                  path = file,
                  relativePath = relative,
                  sizeBytes = sizeBytes,
                  modifiedMillis = modifiedMillis,
                )
              )
              onProgress(rawEntries.size)
            } catch (_: Exception) {
              // Skip unreadable or vanished entries gracefully
            }
            return FileVisitResult.CONTINUE
          }

          override fun visitFileFailed(
            file: Path,
            exc: IOException,
          ): FileVisitResult = FileVisitResult.CONTINUE
        },
      )
    } catch (_: Exception) {
      // Return whatever entries were safely collected before a root-level failure
    }

    return rawEntries
      .sortedBy { it.relativePath }
      .mapIndexed { index, entry -> entry.copy(id = index + 1) }
  }

  internal fun shouldSkipName(name: String): Boolean =
    name.startsWith(".") || name == TRASH_DIR_NAME

  internal fun isInsideUnifiedTrash(path: Path, unifiedTrashRoot: Path?): Boolean {
    if (unifiedTrashRoot == null) return false
    return runCatching { path.toAbsolutePath().normalize().startsWith(unifiedTrashRoot) }
      .getOrDefault(false)
  }

  private fun safeIsDirectory(path: Path): Boolean =
    try {
      Files.isDirectory(path)
    } catch (_: Exception) {
      false
    }

  internal fun safeIsSymbolicLink(path: Path): Boolean =
    try {
      Files.isSymbolicLink(path)
    } catch (_: Exception) {
      true
    }
}
