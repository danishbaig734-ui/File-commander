package com.example.filecommander.ai.chat

import com.example.filecommander.ai.FileEntry
import com.example.filecommander.ai.FileScan
import com.example.filecommander.util.FolderNoteStore
import com.example.filecommander.util.PathTokens
import java.nio.file.Path

/**
 * Lightweight, read-only metadata snapshot of a scanned folder used for conversational Chat mode.
 *
 * File contents are never read, and payload serialization only emits relative paths.
 */
data class ChatContext(
  val root: Path,
  val rootLabel: String,
  val scannedAt: Long,
  val totalFiles: Int,
  val totalSizeBytes: Long,
  val recursive: Boolean,
  val extensionBreakdown: List<Pair<String, Int>>,
  val largestFiles: List<FileEntry>,
  val recentlyModified: List<FileEntry>,
  val folderBreakdown: List<Pair<String, Int>>,
  val filesSample: List<FileEntry>,
  val filesTruncated: Boolean,
  val uniqueExtensionCount: Int = extensionBreakdown.size,
  val folderCaptions: Map<String, String> = emptyMap(),
)

/** Builds a [ChatContext] locally using [FileScan.scan] (skips hidden files, symlinks, and trash). */
object ChatContextBuilder {
  const val MAX_EXTENSIONS: Int = 15
  const val MAX_LARGEST_FILES: Int = 20
  const val MAX_RECENT_FILES: Int = 20
  const val MAX_FOLDERS: Int = 20
  const val MAX_FOLDER_DEPTH: Int = 2
  const val MAX_FILES_SAMPLE: Int = 200
  const val SAMPLE_LARGEST_COUNT: Int = 100
  const val SAMPLE_RECENT_COUNT: Int = 50
  const val SAMPLE_ALPHA_COUNT: Int = 50

  suspend fun build(
    root: Path,
    recursive: Boolean,
    onProgress: (String) -> Unit = {},
  ): ChatContext {
    val normalizedRoot = root.toAbsolutePath().normalize()
    onProgress("Reading folder…")
    val entries =
      FileScan.scan(normalizedRoot, recursive) { count ->
        if (count == 1 || count % 25 == 0) {
          onProgress("Reading folder… $count files")
        }
      }
    val existingCaptions = loadRelevantFolderCaptions(normalizedRoot)
    return fromEntries(
      root = normalizedRoot,
      recursive = recursive,
      entries = entries,
      scannedAt = System.currentTimeMillis(),
      folderCaptions = existingCaptions,
    )
  }

  private fun loadRelevantFolderCaptions(root: Path): Map<String, String> {
    val notes = runCatching { FolderNoteStore.loadAllSync() }.getOrDefault(emptyMap())
    if (notes.isEmpty()) return emptyMap()
    val result = LinkedHashMap<String, String>()
    for ((rawKey, note) in notes) {
      val cleanCaption = FolderNoteStore.sanitizeCaption(note.caption) ?: continue
      val displayPath = PathTokens.displayDestination(rawKey, root)
      if (displayPath.isBlank() || displayPath.startsWith("/storage/")) continue
      result[displayPath] = cleanCaption
      if (result.size >= MAX_FOLDER_CAPTIONS) break
    }
    return result
  }

  const val MAX_FOLDER_CAPTIONS: Int = 25

  internal fun fromEntries(
    root: Path,
    recursive: Boolean,
    entries: List<FileEntry>,
    scannedAt: Long = System.currentTimeMillis(),
    folderCaptions: Map<String, String> = emptyMap(),
  ): ChatContext {
    val normalizedRoot = root.toAbsolutePath().normalize()
    val safeEntries =
      entries.map { entry ->
        val cleanRel = sanitizeRelativePath(entry.relativePath, normalizedRoot, entry.path)
        if (cleanRel == entry.relativePath) entry else entry.copy(relativePath = cleanRel)
      }

    var totalBytes = 0L
    val extensionCounts = HashMap<String, Int>()
    val folderCounts = HashMap<String, Int>()

    for (entry in safeEntries) {
      totalBytes += entry.sizeBytes.coerceAtLeast(0L)
      val ext = extractExtension(entry.relativePath)
      extensionCounts[ext] = (extensionCounts[ext] ?: 0) + 1

      val folderKey = extractFolderBucket(entry.relativePath, MAX_FOLDER_DEPTH)
      folderCounts[folderKey] = (folderCounts[folderKey] ?: 0) + 1
    }

    val extensionBreakdown =
      extensionCounts.entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .take(MAX_EXTENSIONS)
        .map { it.key to it.value }

    val folderBreakdown =
      folderCounts.entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .take(MAX_FOLDERS)
        .map { it.key to it.value }

    val sortedBySize =
      safeEntries.sortedWith(compareByDescending<FileEntry> { it.sizeBytes }.thenBy { it.relativePath })
    val sortedByModified =
      safeEntries.sortedWith(
        compareByDescending<FileEntry> { it.modifiedMillis }.thenBy { it.relativePath }
      )
    val sortedAlphabetically = safeEntries.sortedBy { it.relativePath.lowercase() }

    val largestFiles = sortedBySize.take(MAX_LARGEST_FILES)
    val recentlyModified = sortedByModified.take(MAX_RECENT_FILES)

    val filesTruncated = safeEntries.size > MAX_FILES_SAMPLE
    val filesSample =
      if (!filesTruncated) {
        sortedAlphabetically
      } else {
        val deduped = LinkedHashMap<String, FileEntry>(MAX_FILES_SAMPLE)
        val seenIds = HashSet<Int>(MAX_FILES_SAMPLE)
        fun addUpTo(source: List<FileEntry>, limit: Int) {
          var added = 0
          for (entry in source) {
            if (deduped.size >= MAX_FILES_SAMPLE || added >= limit) break
            val key = entry.relativePath
            if (!deduped.containsKey(key) && seenIds.add(entry.id)) {
              deduped[key] = entry
              added += 1
            } else if (!deduped.containsKey(key)) {
              deduped[key] = entry
              added += 1
            }
          }
        }
        addUpTo(sortedBySize, SAMPLE_LARGEST_COUNT)
        addUpTo(sortedByModified, SAMPLE_RECENT_COUNT)
        addUpTo(sortedAlphabetically, SAMPLE_ALPHA_COUNT)
        deduped.values.take(MAX_FILES_SAMPLE)
      }

    return ChatContext(
      root = normalizedRoot,
      rootLabel = buildRootLabel(normalizedRoot),
      scannedAt = scannedAt,
      totalFiles = safeEntries.size,
      totalSizeBytes = totalBytes,
      recursive = recursive,
      extensionBreakdown = extensionBreakdown,
      largestFiles = largestFiles,
      recentlyModified = recentlyModified,
      folderBreakdown = folderBreakdown,
      filesSample = filesSample,
      filesTruncated = filesTruncated,
      uniqueExtensionCount = extensionCounts.size,
      folderCaptions = folderCaptions,
    )
  }

  internal fun buildRootLabel(root: Path): String {
    val normalized = root.toAbsolutePath().normalize()
    val storage = PathTokens.storageRootOrNull()
    if (storage != null) {
      if (normalized == storage) return "Storage"
      if (normalized.startsWith(storage)) {
        val rel = storage.relativize(normalized).toString().replace('\\', '/').trim('/')
        return if (rel.isEmpty()) "Storage" else "Storage/$rel"
      }
    }
    val raw = normalized.toString().replace('\\', '/')
    if (raw.startsWith("/storage/")) {
      val name = normalized.fileName?.toString()?.takeIf { it.isNotBlank() }
      return name ?: "Folder"
    }
    return normalized.fileName?.toString()?.takeIf { it.isNotBlank() } ?: "Folder"
  }

  internal fun sanitizeRelativePath(relativePath: String, root: Path, fullPath: Path): String {
    val normalized = relativePath.replace('\\', '/').trim()
    if (normalized.isNotEmpty() && !normalized.startsWith("/") && !normalized.startsWith("storage/")) {
      return normalized.trimStart('/')
    }
    val computed =
      runCatching { root.relativize(fullPath.toAbsolutePath().normalize()).toString() }
        .getOrNull()
        ?.replace('\\', '/')
        ?.trimStart('/')
    if (!computed.isNullOrBlank() && !computed.startsWith("..") && !computed.startsWith("/")) {
      return computed
    }
    return fullPath.fileName?.toString()?.takeIf { it.isNotBlank() } ?: "file"
  }

  private fun extractExtension(relativePath: String): String {
    val fileName = relativePath.substringAfterLast('/')
    val dotIndex = fileName.lastIndexOf('.')
    if (dotIndex <= 0 || dotIndex >= fileName.lastIndex) return "(none)"
    return fileName.substring(dotIndex + 1).lowercase().ifBlank { "(none)" }
  }

  private fun extractFolderBucket(relativePath: String, maxDepth: Int): String {
    val slashIndex = relativePath.lastIndexOf('/')
    if (slashIndex <= 0) return "(root)"
    val parent = relativePath.substring(0, slashIndex)
    val segments = parent.split('/').filter { it.isNotBlank() }
    if (segments.isEmpty()) return "(root)"
    return segments.take(maxDepth).joinToString("/")
  }
}
