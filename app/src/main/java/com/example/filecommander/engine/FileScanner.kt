package com.example.filecommander.engine

import com.example.filecommander.data.Rule
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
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
 * Scans each source folder of [compiledRule], skips directories and hidden dotfiles (starting with
 * `"."`), applies [CompiledRule.predicate], and returns a sorted, deduplicated list of matching
 * absolute [Path]s. Per-folder errors are logged and skipped without crashing.
 */
fun scan(compiledRule: CompiledRule): List<Path> {
  val maxDepth = if (compiledRule.recursive) Int.MAX_VALUE else 1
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

      Files.walk(folder, maxDepth).use { stream ->
        val iterator = stream.iterator()
        while (iterator.hasNext()) {
          val candidate = iterator.next()
          val fileName = candidate.fileName?.toString() ?: continue
          if (fileName.startsWith(".")) continue
          if (Files.isSymbolicLink(candidate)) continue
          if (Files.isDirectory(candidate)) continue
          if (!compiledRule.predicate(candidate)) continue
          matches.add(candidate.toAbsolutePath().normalize())
        }
      }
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
