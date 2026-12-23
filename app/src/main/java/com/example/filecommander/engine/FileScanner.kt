package com.example.filecommander.engine

import com.example.filecommander.ai.trash.TrashManager
import com.example.filecommander.data.Rule
import com.example.filecommander.engine.ops.TRASH_DIR_NAME
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.logging.Level
import java.util.logging.Logger

private val scannerLogger: Logger = Logger.getLogger("FileCommander.FileScanner")

/** Aggregated preview result showing what an enabled rule would match during a dry run. */
data class DryRunSummary(
  val ruleId: String,
  val ruleName: String,
  val matchCount: Int,
  val totalBytes: Long,
)

/**
 * Scans each source folder of [compiledRule], skips directories, hidden dotfiles (starting with
 * `"."`), symlinks, and the unified global trash folder (and anything inside it), applies
 * [CompiledRule.predicate], and returns a sorted, deduplicated list of matching absolute [Path]s.
 * Per-folder errors are logged and skipped without crashing.
 */
fun scan(compiledRule: CompiledRule): List<Path> {
  val maxDepth = if (compiledRule.recursive) Int.MAX_VALUE else 1
  val unifiedTrashRoot = TrashManager.getUnifiedTrashRootOrNull()
  val matches = LinkedHashSet<Path>()

  for (folder in compiledRule.sourceFolders) {
    try {
      if (!Files.exists(folder) || !Files.isDirectory(folder)) {
        scannerLogger.log(
          Level.WARNING,
          "Skipping missing or non-directory source folder: {0}",
          folder,
        )
        continue
      }

      val normalizedFolder = folder.toAbsolutePath().normalize()
      if (isInsideUnifiedTrash(normalizedFolder, unifiedTrashRoot)) {
        scannerLogger.log(
          Level.WARNING,
          "Skipping unified trash folder: {0}",
          folder,
        )
        continue
      }

      Files.walkFileTree(
        folder,
        emptySet(),
        maxDepth,
        object : SimpleFileVisitor<Path>() {
          override fun preVisitDirectory(
            dir: Path,
            attrs: BasicFileAttributes,
          ): FileVisitResult {
            if (dir == folder) {
              return FileVisitResult.CONTINUE
            }
            val dirName = dir.fileName?.toString().orEmpty()
            return if (
              isInsideUnifiedTrash(dir, unifiedTrashRoot) ||
                dirName.startsWith(".") ||
                dirName == TRASH_DIR_NAME ||
                attrs.isSymbolicLink ||
                Files.isSymbolicLink(dir)
            ) {
              FileVisitResult.SKIP_SUBTREE
            } else {
              FileVisitResult.CONTINUE
            }
          }

          override fun visitFile(
            candidate: Path,
            attrs: BasicFileAttributes,
          ): FileVisitResult {
            val fileName = candidate.fileName?.toString() ?: return FileVisitResult.CONTINUE
            if (isInsideUnifiedTrash(candidate, unifiedTrashRoot)) return FileVisitResult.CONTINUE
            if (fileName.startsWith(".") || fileName == TRASH_DIR_NAME) {
              return FileVisitResult.CONTINUE
            }
            if (attrs.isSymbolicLink || Files.isSymbolicLink(candidate)) {
              return FileVisitResult.CONTINUE
            }
            if (attrs.isDirectory || Files.isDirectory(candidate)) {
              return FileVisitResult.CONTINUE
            }
            if (!compiledRule.predicate(candidate)) return FileVisitResult.CONTINUE
            matches.add(candidate.toAbsolutePath().normalize())
            return FileVisitResult.CONTINUE
          }

          override fun visitFileFailed(
            file: Path,
            exc: IOException,
          ): FileVisitResult = FileVisitResult.CONTINUE
        },
      )
    } catch (e: Exception) {
      scannerLogger.log(
        Level.WARNING,
        "Failed to scan folder $folder for rule '${compiledRule.ruleName}': ${e.message}",
        e,
      )
    }
  }

  return matches.sorted()
}

private fun isInsideUnifiedTrash(path: Path, unifiedTrashRoot: Path?): Boolean {
  if (unifiedTrashRoot == null) return false
  return runCatching { path.toAbsolutePath().normalize().startsWith(unifiedTrashRoot) }
    .getOrDefault(false)
}

/**
 * Evaluates all enabled [rules] without moving any files and returns a [DryRunSummary] per enabled
 * rule containing match counts and total matched bytes.
 */
fun dryRun(rules: List<Rule>): List<DryRunSummary> =
  rules
    .filter { it.enabled }
    .map { rule ->
      val compiled = compileRule(rule)
      val matchedPaths = scan(compiled)
      val totalBytes =
        matchedPaths.sumOf { path ->
          try {
            Files.size(path)
          } catch (_: IOException) {
            0L
          } catch (_: SecurityException) {
            0L
          }
        }
      DryRunSummary(
        ruleId = compiled.ruleId,
        ruleName = compiled.ruleName,
        matchCount = matchedPaths.size,
        totalBytes = totalBytes,
      )
    }
