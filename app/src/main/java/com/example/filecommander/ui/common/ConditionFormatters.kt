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
      val list = extensions.sorted().joinToString(", ")
      "ext: $list"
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
