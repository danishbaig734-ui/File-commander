package com.example.filecommander.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

@Serializable
data class FolderNote(
    val caption: String,
    val updatedAt: Long,
)

/**
 * Persists short one-line folder captions/tags keyed by tokenized path (e.g. `{STORAGE}/APKs/Apps`)
 * in `<storageRoot>/.filecommander_folders.json`.
 */
object FolderNoteStore {
    const val MAX_CAPTION_CHARS: Int = 64
    const val MAX_CAPTION_WORDS: Int = 10

    private data class CacheEntry(
        val filePath: String,
        val lastModifiedMillis: Long,
        val sizeBytes: Long,
        val notes: Map<String, FolderNote>,
    )

    private val mutex = Mutex()
    @Volatile private var cache: CacheEntry? = null
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * Normalizes a raw caption to a single trimmed line with at most [MAX_CAPTION_WORDS] words
     * and [MAX_CAPTION_CHARS] characters, stripping surrounding punctuation noise.
     * Returns null when blank.
     */
    fun sanitizeCaption(raw: String?): String? {
        if (raw == null) return null
        val singleLine = raw
            .replace('\r', ' ')
            .replace('\n', ' ')
            .replace('\t', ' ')
            .replace(Regex("[#*`<>\\[\\]{}|]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
            .trim { it.isWhitespace() || it in ".,;:!?-_\"'()/" }
        if (singleLine.isEmpty()) return null
        val words = singleLine.split(' ')
        val limitedWords = if (words.size > MAX_CAPTION_WORDS) {
            words.take(MAX_CAPTION_WORDS).joinToString(" ")
        } else {
            singleLine
        }
        val limitedChars = if (limitedWords.length > MAX_CAPTION_CHARS) {
            limitedWords.take(MAX_CAPTION_CHARS)
        } else {
            limitedWords
        }
        val cleaned = limitedChars.trim { it.isWhitespace() || it in ".,;:!?-_\"'()/" }
        return cleaned.ifEmpty { null }
    }

    /**
     * Produces a safe fallback caption derived from a folder's name or `"organized folder"`.
     */
    fun fallbackCaption(destPath: String): String {
        val lastSegment = destPath.trim().replace('\\', '/').trimEnd('/').substringAfterLast('/')
        return sanitizeCaption(lastSegment.replace('_', ' ').replace('-', ' '))
            ?.lowercase()
            ?: "organized folder"
    }

    /**
     * Synchronously reads all saved folder notes. Returns an empty map if missing or corrupt.
     */
    fun loadAllSync(): Map<String, FolderNote> {
        val file = PathTokens.folderNotesFileOrNull() ?: return emptyMap()
        return readFromFile(file)
    }

    /**
     * Reads all saved folder notes. Returns an empty map if missing or corrupt.
     */
    suspend fun loadAll(): Map<String, FolderNote> = withContext(Dispatchers.IO) {
        mutex.withLock {
            loadAllSync()
        }
    }

    /**
     * Merges [notes] (path -> raw caption) into the existing JSON store and writes atomically.
     * Blank captions are ignored unless [removeBlank] is true, in which case existing entries are removed.
     */
    suspend fun saveMerged(
        notes: Map<String, String>,
        removeBlank: Boolean = false,
        nowMillis: Long = System.currentTimeMillis(),
    ) = withContext(Dispatchers.IO) {
        if (notes.isEmpty()) return@withContext
        val file = PathTokens.folderNotesFileOrNull() ?: return@withContext
        mutex.withLock {
            val current = readFromFile(file).toMutableMap()
            var changed = false
            for ((rawPath, rawCaption) in notes) {
                val key = normalizeKey(rawPath) ?: continue
                val clean = sanitizeCaption(rawCaption)
                if (clean == null) {
                    if (removeBlank && current.remove(key) != null) {
                        changed = true
                    }
                } else {
                    val existing = current[key]
                    if (existing?.caption != clean) {
                        current[key] = FolderNote(caption = clean, updatedAt = nowMillis)
                        changed = true
                    }
                }
            }
            if (!changed) return@withLock
            val sorted = current.toSortedMap()
            writeAtomically(file, sorted)
            cache = buildCacheEntry(file, sorted)
        }
    }

    /**
     * Saves or removes a single caption entry.
     */
    suspend fun saveSingle(path: String, caption: String, nowMillis: Long = System.currentTimeMillis()) {
        saveMerged(mapOf(path to caption), removeBlank = true, nowMillis = nowMillis)
    }

    /**
     * Looks up the saved caption for [path] (accepts tokenized `{STORAGE}/...` or absolute paths).
     */
    suspend fun getCaption(path: String): String? {
        val key = normalizeKey(path) ?: return null
        return loadAll()[key]?.caption
    }

    /** Returns a cached caption synchronously without touching disk. */
    fun getCachedCaption(path: String): String? {
        val file = PathTokens.folderNotesFileOrNull() ?: return null
        val snapshot = cache ?: return null
        if (snapshot.filePath != file.toAbsolutePath().normalize().toString()) return null
        val key = normalizeKey(path) ?: return null
        return snapshot.notes[key]?.caption
    }

    private fun normalizeKey(rawPath: String): String? {
        val trimmed = rawPath.trim().replace('\\', '/')
        if (trimmed.isEmpty()) return null
        return PathTokens.toNoteKey(trimmed)
    }

    private fun readFromFile(file: Path): Map<String, FolderNote> {
        val normalizedPath = file.toAbsolutePath().normalize().toString()
        return try {
            if (!Files.exists(file) || !Files.isRegularFile(file)) {
                cache = null
                return emptyMap()
            }
            val mtime = Files.getLastModifiedTime(file).toMillis()
            val size = Files.size(file)
            val cached = cache
            if (cached != null &&
                cached.filePath == normalizedPath &&
                cached.lastModifiedMillis == mtime &&
                cached.sizeBytes == size
            ) {
                return cached.notes
            }
            val content = Files.readString(file, StandardCharsets.UTF_8)
            if (content.isBlank()) {
                cache = CacheEntry(normalizedPath, mtime, size, emptyMap())
                return emptyMap()
            }
            val decoded = json.decodeFromString<Map<String, FolderNote>>(content)
            val sanitized = decoded.mapNotNull { (k, v) ->
                val cleanCaption = sanitizeCaption(v.caption) ?: return@mapNotNull null
                val cleanKey = k.trim().replace('\\', '/').trimEnd('/').ifEmpty { return@mapNotNull null }
                cleanKey to v.copy(caption = cleanCaption)
            }.toMap()
            cache = CacheEntry(normalizedPath, mtime, size, sanitized)
            sanitized
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    private fun buildCacheEntry(file: Path, notes: Map<String, FolderNote>): CacheEntry? {
        return try {
            if (!Files.exists(file) || !Files.isRegularFile(file)) return null
            CacheEntry(
                filePath = file.toAbsolutePath().normalize().toString(),
                lastModifiedMillis = Files.getLastModifiedTime(file).toMillis(),
                sizeBytes = Files.size(file),
                notes = notes.toMap(),
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeAtomically(file: Path, notes: Map<String, FolderNote>) {
        val parent = file.parent
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent)
        }
        val temp = parent?.resolve(".${file.fileName}.tmp")
            ?: file.resolveSibling(".${file.fileName}.tmp")
        val payload = json.encodeToString(notes)
        try {
            Files.writeString(
                temp,
                payload,
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE,
            )
            try {
                Files.move(
                    temp,
                    file,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (_: Throwable) {
            try {
                Files.deleteIfExists(temp)
            } catch (_: Throwable) {
                // ignore cleanup failure
            }
        }
    }
}
