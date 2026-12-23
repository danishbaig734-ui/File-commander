package com.example.filecommander.ai

import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Splits scanned [FileEntry] items into bounded JSON request payloads suitable for Gemini calls.
 *
 * Includes only relative paths, rounded KB sizes, modified dates, and up to 40 shallow folder
 * names — never absolute paths or file contents.
 */
object PayloadBuilder {
  const val MAX_FILES_PER_BATCH = 150
  const val MAX_PAYLOAD_CHARS = 12_000
  const val MAX_EXISTING_FOLDERS = 40
  const val MAX_EXISTING_FOLDER_DEPTH = 2

  private const val RESERVED_INDEX_PLACEHOLDER = 999
  private val json = Json { encodeDefaults = true }

  data class Batch(
    val index: Int,
    val totalBatches: Int,
    val entries: List<FileEntry>,
    val payloadJson: String,
  )

  fun buildBatches(
    root: Path,
    entries: List<FileEntry>,
    userInstruction: String,
  ): List<Batch> {
    if (entries.isEmpty()) {
      return emptyList()
    }

    val rootName =
      root.fileName?.toString()?.takeIf { it.isNotBlank() } ?: "root"
    val existingFolders = collectExistingFolders(root)

    // Pre-encode individual file JSON objects once for fast, exact length accounting.
    val encodedFiles =
      entries.map { entry ->
        val obj = buildJsonObject {
          put("id", entry.id)
          put("path", entry.relativePath)
          put("sizeKb", (entry.sizeBytes.coerceAtLeast(0L) / 1024L))
          put("modified", formatModifiedDate(entry.modifiedMillis))
        }
        entry to json.encodeToString(JsonObject.serializer(), obj)
      }

    // Measure header overhead using a 3-digit placeholder for batchIndex/batchCount so final
    // serialized payloads stay strictly under MAX_PAYLOAD_CHARS for up to 999 batches.
    val overheadChars =
      buildPayloadJson(
          rootName = rootName,
          batchIndex = RESERVED_INDEX_PLACEHOLDER,
          batchCount = RESERVED_INDEX_PLACEHOLDER,
          existingFolders = existingFolders,
          userInstruction = userInstruction,
          encodedFileObjects = emptyList(),
        )
        .length

    val groups = mutableListOf<List<Pair<FileEntry, String>>>()
    var currentGroup = mutableListOf<Pair<FileEntry, String>>()
    var currentChars = overheadChars

    for (pair in encodedFiles) {
      val fileJsonLength = pair.second.length
      val commaOverhead = if (currentGroup.isEmpty()) 0 else 1
      val projectedChars = currentChars + commaOverhead + fileJsonLength

      val wouldExceedCount = currentGroup.size >= MAX_FILES_PER_BATCH
      val wouldExceedChars = projectedChars > MAX_PAYLOAD_CHARS

      if (currentGroup.isNotEmpty() && (wouldExceedCount || wouldExceedChars)) {
        groups.add(currentGroup)
        currentGroup = mutableListOf(pair)
        currentChars = overheadChars + fileJsonLength
      } else {
        currentGroup.add(pair)
        currentChars = projectedChars
      }
    }

    if (currentGroup.isNotEmpty()) {
      groups.add(currentGroup)
    }

    val totalBatches = groups.size
    return groups.mapIndexed { idx, group ->
      val batchIndex = idx + 1
      val payloadJson =
        buildPayloadJson(
          rootName = rootName,
          batchIndex = batchIndex,
          batchCount = totalBatches,
          existingFolders = existingFolders,
          userInstruction = userInstruction,
          encodedFileObjects = group.map { it.second },
        )
      Batch(
        index = batchIndex,
        totalBatches = totalBatches,
        entries = group.map { it.first },
        payloadJson = payloadJson,
      )
    }
  }

  internal fun collectExistingFolders(root: Path): List<String> {
    if (!isReadableDirectory(root)) {
      return emptyList()
    }

    val folders = sortedSetOf<String>()

    try {
      Files.walkFileTree(
        root,
        emptySet(),
        MAX_EXISTING_FOLDER_DEPTH,
        object : SimpleFileVisitor<Path>() {
          override fun preVisitDirectory(
            dir: Path,
            attrs: BasicFileAttributes,
          ): FileVisitResult {
            if (dir == root) {
              return FileVisitResult.CONTINUE
            }
            val name = dir.fileName?.toString().orEmpty()
            if (
              FileScan.shouldSkipName(name) ||
                attrs.isSymbolicLink ||
                FileScan.safeIsSymbolicLink(dir)
            ) {
              return FileVisitResult.SKIP_SUBTREE
            }
            addRelativeFolder(root, dir, folders)
            return FileVisitResult.CONTINUE
          }

          // Directories sitting exactly at maxDepth are passed to visitFile by walkFileTree.
          override fun visitFile(
            file: Path,
            attrs: BasicFileAttributes,
          ): FileVisitResult {
            try {
              if (!attrs.isDirectory) {
                return FileVisitResult.CONTINUE
              }
              val name = file.fileName?.toString().orEmpty()
              if (
                FileScan.shouldSkipName(name) ||
                  attrs.isSymbolicLink ||
                  FileScan.safeIsSymbolicLink(file)
              ) {
                return FileVisitResult.CONTINUE
              }
              addRelativeFolder(root, file, folders)
            } catch (_: Exception) {
              // Skip unreadable directory entries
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
      // Return whatever folders were safely discovered
    }

    return folders.take(MAX_EXISTING_FOLDERS)
  }

  private fun addRelativeFolder(root: Path, dir: Path, destination: MutableSet<String>) {
    try {
      val relative = root.relativize(dir).toString().replace('\\', '/')
      if (relative.isNotEmpty()) {
        destination.add(relative)
      }
    } catch (_: Exception) {
      // Ignore path relativization issues
    }
  }

  private fun isReadableDirectory(path: Path): Boolean =
    try {
      Files.isDirectory(path) && !FileScan.safeIsSymbolicLink(path)
    } catch (_: Exception) {
      false
    }

  private fun buildPayloadJson(
    rootName: String,
    batchIndex: Int,
    batchCount: Int,
    existingFolders: List<String>,
    userInstruction: String,
    encodedFileObjects: List<String>,
  ): String {
    val headerObject = buildJsonObject {
      put("rootName", rootName)
      put("batchIndex", batchIndex)
      put("batchCount", batchCount)
      put("existingFolders", buildJsonArray { existingFolders.forEach { add(jsonPrimitiveOf(it)) } })
      put("userInstruction", userInstruction)
    }
    val headerJson = json.encodeToString(JsonObject.serializer(), headerObject)
    val prefix = headerJson.removeSuffix("}")
    val filesArray = encodedFileObjects.joinToString(separator = ",", prefix = "[", postfix = "]")
    return "$prefix,\"files\":$filesArray}"
  }

  private fun jsonPrimitiveOf(value: String) = kotlinx.serialization.json.JsonPrimitive(value)

  private fun formatModifiedDate(modifiedMillis: Long): String =
    Instant.ofEpochMilli(modifiedMillis).atZone(ZoneOffset.UTC).toLocalDate().toString()
}
