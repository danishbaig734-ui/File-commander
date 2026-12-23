package com.example.filecommander.ai.chat

import com.example.filecommander.ai.FileEntry
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.roundToLong
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Serializes a [ChatContext] into a compact, budget-capped JSON payload for Gemini Chat mode.
 *
 * Guarantees the emitted string stays under [maxChars] (default ~14,000 chars) by dropping the
 * general `files` list first, then `recentFiles` and `largestFiles`, while preserving summary
 * stats and explaining any omissions clearly in `sampleNote`.
 */
object ChatPayload {
  const val DEFAULT_MAX_CHARS: Int = 14_000
  private const val BYTES_PER_KB = 1_024.0
  private const val BYTES_PER_MB = 1_048_576.0
  private val compactJson = Json { prettyPrint = false }

  fun build(context: ChatContext, maxChars: Int = DEFAULT_MAX_CHARS): String {
    val fullNote =
      if (context.filesTruncated) {
        "Showing ${context.filesSample.size} of ${context.totalFiles} files: largest, recent, and first alphabetically"
      } else {
        null
      }

    val fullCandidate =
      encode(
        context = context,
        extensions = context.extensionBreakdown,
        folders = context.folderBreakdown,
        folderCaptions = context.folderCaptions.takeIf { it.isNotEmpty() },
        largestFiles = context.largestFiles,
        recentFiles = context.recentlyModified,
        files = context.filesSample,
        truncated = context.filesTruncated,
        sampleNote = fullNote,
      )
    if (fullCandidate.length <= maxChars) return fullCandidate

    // Step 1: Drop the general files sample first.
    val withoutFiles =
      encode(
        context = context,
        extensions = context.extensionBreakdown,
        folders = context.folderBreakdown,
        folderCaptions = context.folderCaptions.takeIf { it.isNotEmpty() },
        largestFiles = context.largestFiles,
        recentFiles = context.recentlyModified,
        files = null,
        truncated = true,
        sampleNote =
          "File list omitted to fit size limit; showing summary stats, largest, and recent files of ${context.totalFiles} total.",
      )
    if (withoutFiles.length <= maxChars) return withoutFiles

    // Step 2: Drop recentFiles while keeping largestFiles.
    val withoutRecent =
      encode(
        context = context,
        extensions = context.extensionBreakdown,
        folders = context.folderBreakdown,
        folderCaptions = context.folderCaptions.takeIf { it.isNotEmpty() },
        largestFiles = context.largestFiles,
        recentFiles = null,
        files = null,
        truncated = true,
        sampleNote =
          "File and recent-file lists omitted to fit size limit; showing summary stats and largest files of ${context.totalFiles} total.",
      )
    if (withoutRecent.length <= maxChars) return withoutRecent

    // Step 3: Drop largestFiles too, keeping stats, extensions, and folders.
    val statsOnly =
      encode(
        context = context,
        extensions = context.extensionBreakdown,
        folders = context.folderBreakdown,
        folderCaptions = null,
        largestFiles = null,
        recentFiles = null,
        files = null,
        truncated = true,
        sampleNote =
          "Individual file lists omitted to fit size limit; showing summary stats only for ${context.totalFiles} files.",
      )
    if (statsOnly.length <= maxChars) return statsOnly

    // Step 4: Last-resort trim of folders/extensions if the caller specifies a very small budget.
    val trimmedFolders = context.folderBreakdown.take(5)
    val trimmedExtensions = context.extensionBreakdown.take(8)
    val compactStats =
      encode(
        context = context,
        extensions = trimmedExtensions,
        folders = trimmedFolders,
        folderCaptions = null,
        largestFiles = null,
        recentFiles = null,
        files = null,
        truncated = true,
        sampleNote =
          "Details trimmed to fit size limit; showing summary counts only for ${context.totalFiles} files.",
      )
    if (compactStats.length <= maxChars) return compactStats

    return encode(
      context = context,
      extensions = emptyList(),
      folders = emptyList(),
      folderCaptions = null,
      largestFiles = null,
      recentFiles = null,
      files = null,
      truncated = true,
      sampleNote = "Summary only for ${context.totalFiles} files.",
    )
  }

  private fun encode(
    context: ChatContext,
    extensions: List<Pair<String, Int>>,
    folders: List<Pair<String, Int>>,
    folderCaptions: Map<String, String>?,
    largestFiles: List<FileEntry>?,
    recentFiles: List<FileEntry>?,
    files: List<FileEntry>?,
    truncated: Boolean,
    sampleNote: String?,
  ): String {
    val obj = buildJsonObject {
      put("folder", sanitizeFolderLabel(context.rootLabel))
      put("recursive", context.recursive)
      put("totalFiles", context.totalFiles)
      put("totalSizeMb", bytesToMb(context.totalSizeBytes))
      put("truncated", truncated)
      put("extensions", encodePairs(extensions))
      put("folders", encodePairs(folders))
      if (!folderCaptions.isNullOrEmpty()) {
        put(
          "folderCaptions",
          buildJsonObject {
            folderCaptions.forEach { (folder, caption) ->
              put(sanitizeFolderLabel(folder), caption)
            }
          },
        )
      }
      if (largestFiles != null) {
        put("largestFiles", encodeFilesMb(largestFiles))
      }
      if (recentFiles != null) {
        put("recentFiles", encodeFilesKb(recentFiles))
      }
      if (files != null) {
        put("files", encodeFilesKb(files))
      }
      if (!sampleNote.isNullOrBlank()) {
        put("sampleNote", sampleNote)
      }
    }
    return compactJson.encodeToString(JsonObject.serializer(), obj)
  }

  private fun encodePairs(pairs: List<Pair<String, Int>>): JsonArray = buildJsonArray {
    pairs.forEach { (label, count) ->
      add(
        buildJsonArray {
          add(JsonPrimitive(label))
          add(JsonPrimitive(count))
        }
      )
    }
  }

  private fun encodeFilesMb(entries: List<FileEntry>): JsonArray = buildJsonArray {
    entries.forEach { entry ->
      add(
        buildJsonObject {
          put("path", safeRelativePath(entry.relativePath))
          put("sizeMb", bytesToMb(entry.sizeBytes))
          put("modified", formatDate(entry.modifiedMillis))
        }
      )
    }
  }

  private fun encodeFilesKb(entries: List<FileEntry>): JsonArray = buildJsonArray {
    entries.forEach { entry ->
      add(
        buildJsonObject {
          put("path", safeRelativePath(entry.relativePath))
          put("sizeKb", bytesToKb(entry.sizeBytes))
          put("modified", formatDate(entry.modifiedMillis))
        }
      )
    }
  }

  private fun safeRelativePath(relativePath: String): String {
    val normalized = relativePath.replace('\\', '/').trim()
    return if (normalized.startsWith("/storage/")) {
      normalized.substringAfterLast('/').ifBlank { "file" }
    } else {
      normalized.trimStart('/')
    }
  }

  private fun sanitizeFolderLabel(label: String): String {
    val normalized = label.replace('\\', '/').trim()
    return if (normalized.startsWith("/storage/")) {
      normalized.substringAfterLast('/').ifBlank { "Folder" }
    } else {
      normalized.ifBlank { "Folder" }
    }
  }

  private fun bytesToKb(bytes: Long): Long =
    (bytes.coerceAtLeast(0L) / BYTES_PER_KB).roundToLong()

  private fun bytesToMb(bytes: Long): Double {
    val mb = bytes.coerceAtLeast(0L) / BYTES_PER_MB
    return (mb * 10.0).roundToLong() / 10.0
  }

  private fun formatDate(millis: Long): String {
    if (millis <= 0L) return ""
    return try {
      Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString()
    } catch (_: Exception) {
      ""
    }
  }
}
