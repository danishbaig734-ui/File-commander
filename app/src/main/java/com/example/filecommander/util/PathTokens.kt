package com.example.filecommander.util

import android.os.Environment
import java.nio.file.Path

/**
 * Shared helpers for representing paths relative to external storage using the `{STORAGE}` token.
 */
object PathTokens {
    const val STORAGE_TOKEN: String = "{STORAGE}"
    const val TRASH_DIR_NAME: String = ".filecommander_trash"
    const val FOLDER_NOTES_FILE_NAME: String = ".filecommander_folders.json"

    @Volatile
    private var testStorageRootOverride: Path? = null

    /**
     * Test hook for overriding external storage root in JVM unit tests where
     * [Environment.getExternalStorageDirectory] is unavailable.
     */
    internal fun setStorageRootForTest(root: Path?) {
        testStorageRootOverride = root?.toAbsolutePath()?.normalize()
    }

    /**
     * Returns the normalized external storage root, or null if unavailable in the current environment.
     */
    fun storageRootOrNull(): Path? {
        testStorageRootOverride?.let { return it }
        return try {
            Environment.getExternalStorageDirectory()?.toPath()?.toAbsolutePath()?.normalize()
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Returns the normalized external storage root.
     */
    fun storageRoot(): Path {
        return storageRootOrNull()
            ?: throw IllegalStateException("External storage root is unavailable")
    }

    /**
     * Returns the unified trash root (`<storageRoot>/.filecommander_trash`), or null if storage root is unavailable.
     */
    fun unifiedTrashRootOrNull(): Path? {
        return storageRootOrNull()?.resolve(TRASH_DIR_NAME)?.toAbsolutePath()?.normalize()
    }

    /**
     * Returns the unified trash root (`<storageRoot>/.filecommander_trash`).
     */
    fun unifiedTrashRoot(): Path {
        return storageRoot().resolve(TRASH_DIR_NAME).toAbsolutePath().normalize()
    }

    /**
     * Returns the hidden folder captions store path (`<storageRoot>/.filecommander_folders.json`),
     * or null if storage root is unavailable.
     */
    fun folderNotesFileOrNull(): Path? {
        return storageRootOrNull()?.resolve(FOLDER_NOTES_FILE_NAME)?.toAbsolutePath()?.normalize()
    }

    /**
     * Returns the hidden folder captions store path (`<storageRoot>/.filecommander_folders.json`).
     */
    fun folderNotesFile(): Path {
        return storageRoot().resolve(FOLDER_NOTES_FILE_NAME).toAbsolutePath().normalize()
    }

    /**
     * Returns true if [text] starts with the `{STORAGE}` token either exactly or followed by `/`.
     */
    fun isTokenized(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed == STORAGE_TOKEN || trimmed.startsWith("$STORAGE_TOKEN/")
    }

    /**
     * Converts [path] to `{STORAGE}/relative/path` when inside [storageRoot], otherwise returns
     * the normalized absolute path with forward slashes.
     */
    fun toTokenized(path: Path): String {
        val normalized = path.toAbsolutePath().normalize()
        val root = storageRootOrNull()
        if (root != null) {
            if (normalized == root) return STORAGE_TOKEN
            if (normalized.startsWith(root)) {
                val rel = root.relativize(normalized).toString().replace('\\', '/').trim('/')
                return if (rel.isEmpty()) STORAGE_TOKEN else "$STORAGE_TOKEN/$rel"
            }
        }
        return normalized.toString().replace('\\', '/')
    }

    /**
     * Expands a leading `{STORAGE}` token to the device's external storage root path.
     * Returns [text] unchanged when it does not start with `{STORAGE}` or storage root is unavailable.
     */
    fun fromTokenized(text: String): String {
        val trimmed = text.trim()
        if (!isTokenized(trimmed)) return text
        val root = storageRootOrNull() ?: return text
        val rootStr = root.toString().replace('\\', '/').trimEnd('/')
        if (trimmed == STORAGE_TOKEN) return rootStr
        val suffix = trimmed.removePrefix("$STORAGE_TOKEN/").replace('\\', '/').trimStart('/')
        return if (suffix.isEmpty()) rootStr else "$rootStr/$suffix"
    }

    /**
     * Formats a destination string for user-facing display:
     * - Under [selectedRoot]: relative path (e.g., `Documents/Invoices`)
     * - Under [storageRoot]: `Storage/<relative>` (e.g., `Storage/PDFs`)
     * - Otherwise: expanded absolute path
     */
    fun displayDestination(dest: String, selectedRoot: Path): String {
        val trimmed = dest.trim().replace('\\', '/')
        if (trimmed.isEmpty()) return ""
        val normSelected = selectedRoot.toAbsolutePath().normalize()
        val storage = storageRootOrNull()

        val expandedPath: Path? = try {
            when {
                trimmed == STORAGE_TOKEN -> storage
                trimmed.startsWith("$STORAGE_TOKEN/") -> {
                    if (storage == null) null
                    else storage.resolve(trimmed.removePrefix("$STORAGE_TOKEN/").trimStart('/'))
                        .toAbsolutePath()
                        .normalize()
                }
                trimmed.startsWith("/") -> Path.of(trimmed).toAbsolutePath().normalize()
                else -> normSelected.resolve(trimmed).toAbsolutePath().normalize()
            }
        } catch (_: Exception) {
            null
        }

        if (expandedPath == null) {
            return if (trimmed.startsWith("$STORAGE_TOKEN/")) {
                "Storage/${trimmed.removePrefix("$STORAGE_TOKEN/").trimStart('/')}"
            } else {
                trimmed
            }
        }

        if (expandedPath == normSelected) {
            return normSelected.fileName?.toString() ?: normSelected.toString()
        }
        if (expandedPath.startsWith(normSelected)) {
            return normSelected.relativize(expandedPath).toString().replace('\\', '/').trim('/')
        }
        if (storage != null) {
            if (expandedPath == storage) return "Storage"
            if (expandedPath.startsWith(storage)) {
                val rel = storage.relativize(expandedPath).toString().replace('\\', '/').trim('/')
                return if (rel.isEmpty()) "Storage" else "Storage/$rel"
            }
        }
        return expandedPath.toString().replace('\\', '/')
    }

    /**
     * Resolves a destination key (relative to [selectedRoot], `{STORAGE}/...`, or absolute) into
     * a canonical key for [FolderNoteStore]: tokenized when under [storageRoot], else normalized path.
     */
    fun toNoteKey(dest: String, selectedRoot: Path? = null): String? {
        val trimmed = dest.trim().replace('\\', '/')
        if (trimmed.isEmpty()) return null
        val storage = storageRootOrNull()
        val resolved: Path = try {
            when {
                trimmed == STORAGE_TOKEN -> storage ?: return STORAGE_TOKEN
                trimmed.startsWith("$STORAGE_TOKEN/") -> {
                    val rel = trimmed.removePrefix("$STORAGE_TOKEN/").trim('/')
                    if (rel.isEmpty()) return STORAGE_TOKEN
                    if (storage == null) return "$STORAGE_TOKEN/$rel"
                    storage.resolve(rel).toAbsolutePath().normalize()
                }
                trimmed.startsWith("/") -> Path.of(trimmed).toAbsolutePath().normalize()
                selectedRoot != null -> selectedRoot.toAbsolutePath().normalize()
                    .resolve(trimmed)
                    .toAbsolutePath()
                    .normalize()
                else -> return null
            }
        } catch (_: Exception) {
            return null
        }
        return toTokenized(resolved)
    }

    /**
     * Converts a destination string to an expanded displayable full path string.
     */
    fun expandToFullPath(dest: String, selectedRoot: Path): String {
        val trimmed = dest.trim().replace('\\', '/')
        if (trimmed.isEmpty()) return ""
        if (isTokenized(trimmed)) {
            val expanded = fromTokenized(trimmed)
            return try {
                Path.of(expanded).toAbsolutePath().normalize().toString()
            } catch (_: Exception) {
                expanded
            }
        }
        return try {
            val candidate = Path.of(trimmed)
            if (candidate.isAbsolute) {
                candidate.toAbsolutePath().normalize().toString()
            } else {
                selectedRoot.toAbsolutePath().normalize().resolve(trimmed).toAbsolutePath().normalize().toString()
            }
        } catch (_: Exception) {
            trimmed
        }
    }
}
