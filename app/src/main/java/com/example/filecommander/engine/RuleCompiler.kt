package com.example.filecommander.engine

import com.example.filecommander.data.Condition
import com.example.filecommander.data.ConflictPolicy
import com.example.filecommander.data.Rule
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Locale

/**
 * Executable representation of a [Rule] with pre-normalized paths and a composed file predicate.
 */
data class CompiledRule(
  val sourceFolders: List<Path>,
  val recursive: Boolean,
  val predicate: (Path) -> Boolean,
  val destinationFolder: Path,
  val conflictPolicy: ConflictPolicy,
  val ruleName: String,
  val ruleId: String,
)

/**
 * Compiles a declarative [Rule] into a [CompiledRule] whose predicate evaluates cheap in-memory
 * checks first and lazily invokes `Files.size` / `Files.getLastModifiedTime` only when the rule
 * actually contains those conditions (at most once per candidate file).
 */
fun compileRule(rule: Rule): CompiledRule {
  val namePredicates = mutableListOf<(String) -> Boolean>()
  val sizePredicates = mutableListOf<(Long) -> Boolean>()
  val modifiedPredicates = mutableListOf<(Long) -> Boolean>()

  for (condition in rule.conditions) {
    when (condition) {
      is Condition.ExtensionIn -> {
        val normalizedExtensions =
          condition.extensions
            .map { it.trim().removePrefix(".").lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .toSet()
        namePredicates += { fileName ->
          val ext = fileName.lowercase(Locale.ROOT).substringAfterLast('.', "")
          ext in normalizedExtensions
        }
      }

      is Condition.NameContains -> {
        val needle = condition.text
        namePredicates += { fileName -> fileName.contains(needle, ignoreCase = true) }
      }

      is Condition.SizeGreaterThan -> {
        val threshold = condition.bytes
        sizePredicates += { size -> size > threshold }
      }

      is Condition.SizeLessThan -> {
        val threshold = condition.bytes
        sizePredicates += { size -> size < threshold }
      }

      is Condition.ModifiedAfter -> {
        val cutoff = condition.epochMillis
        modifiedPredicates += { millis -> millis > cutoff }
      }

      is Condition.ModifiedBefore -> {
        val cutoff = condition.epochMillis
        modifiedPredicates += { millis -> millis < cutoff }
      }
    }
  }

  val predicate: (Path) -> Boolean = { path ->
    val fileName = path.fileName?.toString()
    if (fileName == null) {
      false
    } else if (!namePredicates.all { it(fileName) }) {
      false
    } else {
      val sizeOk =
        if (sizePredicates.isEmpty()) {
          true
        } else {
          val fileSize =
            try {
              Files.size(path)
            } catch (_: IOException) {
              null
            } catch (_: SecurityException) {
              null
            }
          fileSize != null && sizePredicates.all { it(fileSize) }
        }

      if (!sizeOk) {
        false
      } else if (modifiedPredicates.isEmpty()) {
        true
      } else {
        val lastModifiedMillis =
          try {
            Files.getLastModifiedTime(path).toMillis()
          } catch (_: IOException) {
            null
          } catch (_: SecurityException) {
            null
          }
        lastModifiedMillis != null && modifiedPredicates.all { it(lastModifiedMillis) }
      }
    }
  }

  return CompiledRule(
    sourceFolders = rule.sourceFolders.map { Paths.get(it).toAbsolutePath().normalize() },
    recursive = rule.recursive,
    predicate = predicate,
    destinationFolder = Paths.get(rule.destinationFolder).toAbsolutePath().normalize(),
    conflictPolicy = rule.conflictPolicy,
    ruleName = rule.name,
    ruleId = rule.id,
  )
}
