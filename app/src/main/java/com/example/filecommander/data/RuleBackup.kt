package com.example.filecommander.data

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Pretty-printed JSON serializer inheriting the exact polymorphic [Condition] configuration and
 * defaults from [RuleJson] so backup files match DataStore persistence identically.
 */
val BackupRuleJson: Json = Json(from = RuleJson) { prettyPrint = true }

private val backupListSerializer = ListSerializer(Rule.serializer())
private val backupTimestampFormatter: DateTimeFormatter =
  DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")

/** Result of parsing and validating an imported rules backup JSON document. */
sealed class BackupImportResult {
  data class Ready(val rules: List<Rule>, val skippedCount: Int) : BackupImportResult()

  data class Empty(val skippedCount: Int = 0) : BackupImportResult()

  data object InvalidFile : BackupImportResult()
}

/** Encodes all [rules] (regardless of enabled state) as a pretty-printed JSON array. */
fun encodeRulesBackup(rules: List<Rule>): String =
  BackupRuleJson.encodeToString(backupListSerializer, rules)

/**
 * Parses [rawJson] into a list of [Rule]s using [BackupRuleJson] and skips entries that fail
 * structural validation (`name` blank, `destinationFolder` blank, or `sourceFolders` empty).
 */
fun decodeAndValidateRulesBackup(rawJson: String): BackupImportResult {
  val decoded =
    try {
      BackupRuleJson.decodeFromString(backupListSerializer, rawJson)
    } catch (_: SerializationException) {
      return BackupImportResult.InvalidFile
    } catch (_: IllegalArgumentException) {
      return BackupImportResult.InvalidFile
    }

  if (decoded.isEmpty()) {
    return BackupImportResult.Empty(skippedCount = 0)
  }

  val validRules =
    decoded.filter { rule ->
      rule.name.isNotBlank() &&
        rule.destinationFolder.isNotBlank() &&
        rule.sourceFolders.isNotEmpty()
    }
  val skippedCount = decoded.size - validRules.size
  return if (validRules.isEmpty()) {
    BackupImportResult.Empty(skippedCount = skippedCount)
  } else {
    BackupImportResult.Ready(rules = validRules, skippedCount = skippedCount)
  }
}

/** Builds the suggested SAF backup filename (`file_commander_rules_YYYYMMDD_HHmmss.json`). */
fun suggestedBackupFilename(now: LocalDateTime = LocalDateTime.now()): String =
  "file_commander_rules_${backupTimestampFormatter.format(now)}.json"
