package com.example.filecommander.ui.common

import com.example.filecommander.data.Condition
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

/** Formats a [Condition] into a compact, readable summary label for rule cards and editor chips. */
fun Condition.toSummaryLabel(): String =
  when (this) {
    is Condition.ExtensionIn -> {
      when {
        extensions.isEmpty() -> "ext: none"
        extensions.size > 3 -> "ext: ${extensions.size} types"
        else -> "ext: ${extensions.sorted().joinToString(", ")}"
      }
    }
    is Condition.SizeGreaterThan -> "> ${formatByteSize(bytes)}"
    is Condition.SizeLessThan -> "< ${formatByteSize(bytes)}"
    is Condition.NameContains -> "name: $text"
    is Condition.ModifiedAfter -> "after ${formatEpochDate(epochMillis)}"
    is Condition.ModifiedBefore -> "before ${formatEpochDate(epochMillis)}"
  }

/** Formats byte counts into readable B / KB / MB / GB strings. */
fun formatByteSize(bytes: Long): String {
  if (bytes <= 0L) return "0 B"
  val kb = 1024.0
  val mb = kb * 1024.0
  val gb = mb * 1024.0
  return when {
    bytes >= gb -> formatTrimmed(bytes / gb, "GB")
    bytes >= mb -> formatTrimmed(bytes / mb, "MB")
    bytes >= kb -> formatTrimmed(bytes / kb, "KB")
    else -> "$bytes B"
  }
}

private fun formatTrimmed(value: Double, unit: String): String {
  val text =
    if (value % 1.0 == 0.0) {
      String.format(Locale.US, "%.0f", value)
    } else {
      String.format(Locale.US, "%.1f", value)
    }
  return "$text $unit"
}

/** Formats epoch milliseconds as an ISO local date string (`yyyy-MM-dd`). */
fun formatEpochDate(epochMillis: Long): String =
  Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate().format(dateFormatter)

/** Extracts the trailing folder name for compact card display, falling back to full path. */
fun formatShortFolderPath(path: String): String {
  val trimmed = path.trimEnd('/', '\\')
  if (trimmed.isEmpty()) return path
  val lastSegment = trimmed.substringAfterLast('/').substringAfterLast('\\')
  return lastSegment.ifEmpty { trimmed }
}

/** Formats elapsed time since [epochMillis] as a compact relative string (e.g., `"2h ago"`). */
fun formatRelativeAge(
  epochMillis: Long,
  nowEpochMillis: Long = System.currentTimeMillis(),
): String {
  if (epochMillis <= 0L) return "just now"
  val elapsedSeconds = ((nowEpochMillis - epochMillis) / 1000L).coerceAtLeast(0L)
  return when {
    elapsedSeconds < 60L -> "just now"
    elapsedSeconds < 3_600L -> "${elapsedSeconds / 60L}m ago"
    elapsedSeconds < 86_400L -> "${elapsedSeconds / 3_600L}h ago"
    else -> "${elapsedSeconds / 86_400L}d ago"
  }
}

/**
 * Returns true if [destinationFolder] equals or is nested inside any folder in [sourceFolders],
 * comparing normalized paths on directory separator boundaries.
 */
fun isDestinationInsideSource(destinationFolder: String, sourceFolders: List<String>): Boolean {
  val normalizedDest = normalizeComparablePath(destinationFolder)
  if (normalizedDest.isEmpty()) return false
  return sourceFolders.any { rawSource ->
    val normalizedSource = normalizeComparablePath(rawSource)
    normalizedSource.isNotEmpty() &&
      (normalizedDest == normalizedSource || normalizedDest.startsWith("$normalizedSource/"))
  }
}

private fun normalizeComparablePath(raw: String): String =
  raw.trim().replace('\\', '/').trimEnd('/').ifEmpty { if (raw.contains('/')) "/" else "" }

