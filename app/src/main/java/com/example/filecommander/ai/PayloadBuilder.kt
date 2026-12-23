package com.example.filecommander.ai

import com.example.filecommander.ui.common.toSummaryLabel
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
  const val MAX_EXISTING_RULES = 40
  const val MAX_RULE_CONDITION_CHARS = 120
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
    existingRules: List<com.example.filecommander.data.Rule> = emptyList(),
  ): List<Batch> {
    if (entries.isEmpty()) {
      return emptyList()
    }

    val rootName =
      root.fileName?.toString()?.takeIf { it.isNotBlank() } ?: "root"
    val existingFolders = collectExistingFolders(root)
    val ruleSummaries = buildRuleSummaries(existingRules)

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
          existingRules = ruleSummaries,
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
          existingRules = ruleSummaries,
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

  data class ExistingFolderEntry(
    val path: String,
    val caption: String? = null,
  )

  internal fun collectExistingFolders(root: Path): List<ExistingFolderEntry> {
    val notes = com.example.filecommander.util.FolderNoteStore.loadAllSync()
    val storageRoot = com.example.filecommander.util.PathTokens.storageRootOrNull()
    val entries = linkedMapOf<String, String?>()

    // 1. Saved captions from FolderNoteStore (prioritized so AI reuses them).
    for ((rawKey, note) in notes.entries.sortedBy { it.key }) {
      if (entries.size >= MAX_EXISTING_FOLDERS) break
      if (shouldExcludeTokenizedOrRelativePath(rawKey)) continue
      val cleanCaption = com.example.filecommander.util.FolderNoteStore.sanitizeCaption(note.caption)
      entries[rawKey] = cleanCaption
    }

    // 2. Top-level folders from external storage root (tokenized as {STORAGE}/Name).
    if (storageRoot != null && isReadableDirectory(storageRoot)) {
      try {
        val topDirs = mutableListOf<String>()
        Files.list(storageRoot).use { stream ->
          stream.forEach { child ->
            if (!isReadableDirectory(child)) return@forEach
            val name = child.fileName?.toString().orEmpty()
            if (shouldSkipExistingFolderName(name)) return@forEach
            val tokenized = com.example.filecommander.util.PathTokens.toTokenized(child)
            if (!shouldExcludeTokenizedOrRelativePath(tokenized)) {
              topDirs.add(tokenized)
            }
          }
        }
        for (dirPath in topDirs.sorted()) {
          if (entries.size >= MAX_EXISTING_FOLDERS) break
          if (dirPath !in entries) {
            entries[dirPath] = notes[dirPath]?.caption
          }
        }
      } catch (_: Exception) {
        // Ignore unreadable storage root listing
      }
    }

    // 3. Shallow folders inside selected root (tokenized when inside storageRoot, else relative).
    if (isReadableDirectory(root) && entries.size < MAX_EXISTING_FOLDERS) {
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
                shouldSkipExistingFolderName(name) ||
                  attrs.isSymbolicLink ||
                  FileScan.safeIsSymbolicLink(dir)
              ) {
                return FileVisitResult.SKIP_SUBTREE
              }
              addExistingFolderPath(root, dir, storageRoot, folders)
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
                  shouldSkipExistingFolderName(name) ||
                    attrs.isSymbolicLink ||
                    FileScan.safeIsSymbolicLink(file)
                ) {
                  return FileVisitResult.CONTINUE
                }
                addExistingFolderPath(root, file, storageRoot, folders)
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

      for (folderPath in folders) {
        if (entries.size >= MAX_EXISTING_FOLDERS) break
        if (shouldExcludeTokenizedOrRelativePath(folderPath)) continue
        if (folderPath !in entries) {
          entries[folderPath] = notes[folderPath]?.caption
        }
      }
    }

    return entries.entries
      .take(MAX_EXISTING_FOLDERS)
      .map { (path, caption) -> ExistingFolderEntry(path = path, caption = caption) }
  }

  private fun shouldSkipExistingFolderName(name: String): Boolean =
    FileScan.shouldSkipName(name) ||
      name.equals("Android", ignoreCase = true) ||
      name.equals(com.example.filecommander.util.PathTokens.TRASH_DIR_NAME, ignoreCase = true) ||
      name.equals(com.example.filecommander.util.PathTokens.FOLDER_NOTES_FILE_NAME, ignoreCase = true)

  private fun shouldExcludeTokenizedOrRelativePath(pathStr: String): Boolean {
    val trimmed = pathStr.trim().replace('\\', '/')
    if (trimmed.isEmpty() || trimmed == com.example.filecommander.util.PathTokens.STORAGE_TOKEN) return true
    val withoutPrefix = trimmed.removePrefix("${com.example.filecommander.util.PathTokens.STORAGE_TOKEN}/")
    val segments = withoutPrefix.split('/').filter { it.isNotEmpty() }
    if (segments.isEmpty()) return true
    if (segments.any { it.startsWith(".") }) return true
    if (segments[0].equals("Android", ignoreCase = true)) return true
    if (segments.any { it.equals(com.example.filecommander.util.PathTokens.TRASH_DIR_NAME, ignoreCase = true) }) {
      return true
    }
    return false
  }

  private fun addExistingFolderPath(
    root: Path,
    dir: Path,
    storageRoot: Path?,
    destination: MutableSet<String>,
  ) {
    try {
      val normDir = dir.toAbsolutePath().normalize()
      val formatted =
        if (storageRoot != null && normDir.startsWith(storageRoot) && normDir != storageRoot) {
          com.example.filecommander.util.PathTokens.toTokenized(normDir)
        } else {
          root.relativize(dir).toString().replace('\\', '/')
        }
      if (formatted.isNotEmpty()) {
        destination.add(formatted)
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

  data class ExistingRuleSummary(
    val name: String,
    val enabled: Boolean,
    val sourceFolders: List<String>,
    val destination: String,
    val recursive: Boolean,
    val conditions: String,
    val conflictPolicy: String,
  )

  internal fun buildRuleSummaries(
    rules: List<com.example.filecommander.data.Rule>,
  ): List<ExistingRuleSummary> {
    if (rules.isEmpty()) return emptyList()
    return rules.take(MAX_EXISTING_RULES).map { rule ->
      val tokenizedSources = rule.sourceFolders.map { tokenizeRulePath(it) }
      val tokenizedDest = tokenizeRulePath(rule.destinationFolder)
      val conditionSummary =
        rule.conditions
          .joinToString(separator = "; ") { condition -> condition.toSummaryLabel() }
          .trim()
          .take(MAX_RULE_CONDITION_CHARS)
      ExistingRuleSummary(
        name = rule.name,
        enabled = rule.enabled,
        sourceFolders = tokenizedSources,
        destination = tokenizedDest,
        recursive = rule.recursive,
        conditions = conditionSummary,
        conflictPolicy = rule.conflictPolicy.name,
      )
    }
  }

  private fun tokenizeRulePath(rawPath: String): String {
    val trimmed = rawPath.trim()
    if (trimmed.isEmpty()) return ""
    if (com.example.filecommander.util.PathTokens.isTokenized(trimmed)) {
      return trimmed.replace('\\', '/')
    }
    return try {
      com.example.filecommander.util.PathTokens.toTokenized(java.nio.file.Paths.get(trimmed))
    } catch (_: Exception) {
      trimmed.replace('\\', '/')
    }
  }

  private fun buildPayloadJson(
    rootName: String,
    batchIndex: Int,
    batchCount: Int,
    existingFolders: List<ExistingFolderEntry>,
    existingRules: List<ExistingRuleSummary>,
    userInstruction: String,
    encodedFileObjects: List<String>,
  ): String {
    val headerObject = buildJsonObject {
      put("rootName", rootName)
      put("storageRoot", com.example.filecommander.util.PathTokens.STORAGE_TOKEN)
      put("batchIndex", batchIndex)
      put("batchCount", batchCount)
      put(
        "existingFolders",
        buildJsonArray {
          existingFolders.forEach { folder ->
            add(
              buildJsonObject {
                put("path", folder.path)
                val caption = folder.caption?.trim()
                if (!caption.isNullOrEmpty()) {
                  put("caption", caption)
                }
              }
            )
          }
        },
      )
      put(
        "existingRules",
        buildJsonArray {
          existingRules.forEach { rule ->
            add(
              buildJsonObject {
                put("name", rule.name)
                put("enabled", rule.enabled)
                put(
                  "sourceFolders",
                  buildJsonArray {
                    rule.sourceFolders.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
                  },
                )
                put("destination", rule.destination)
                put("recursive", rule.recursive)
                put("conditions", rule.conditions)
                put("conflictPolicy", rule.conflictPolicy)
              }
            )
          }
        },
      )
      put("userInstruction", userInstruction)
    }
    val headerJson = json.encodeToString(JsonObject.serializer(), headerObject)
    val prefix = headerJson.removeSuffix("}")
    val filesArray = encodedFileObjects.joinToString(separator = ",", prefix = "[", postfix = "]")
    return "$prefix,\"files\":$filesArray}"
  }

  private fun formatModifiedDate(modifiedMillis: Long): String =
    Instant.ofEpochMilli(modifiedMillis).atZone(ZoneOffset.UTC).toLocalDate().toString()
}
