package com.example.filecommander.data

import android.os.Environment
import java.io.File
import java.util.UUID

/**
 * Provides the built-in starter rules seeded automatically on first launch so File Commander works
 * immediately out of the box without manual rule creation.
 */
object DefaultRulesProvider {

  fun buildDefaultRules(): List<Rule> {
    val storageRoot =
      runCatching { Environment.getExternalStorageDirectory().absolutePath }
        .getOrNull()
        ?.takeIf { it.isNotBlank() }
        ?: "/storage/emulated/0"

    val downloadsDir =
      runCatching {
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
      }
        .getOrNull()
        ?.takeIf { it.isNotBlank() }
        ?: File(storageRoot, "Download").absolutePath

    return buildDefaultRules(
      storageRootPath = storageRoot,
      downloadsPath = downloadsDir,
    )
  }

  /** Pure helper constructing the 8 default rules for explicit storage/download roots. */
  fun buildDefaultRules(
    storageRootPath: String,
    downloadsPath: String,
  ): List<Rule> {
    val sources = listOf(downloadsPath)

    fun rule(name: String, destFolderName: String, extensions: Set<String>): Rule =
      Rule(
        id = UUID.randomUUID().toString(),
        name = name,
        enabled = true,
        sourceFolders = sources,
        recursive = true,
        conditions = listOf(Condition.ExtensionIn(extensions)),
        destinationFolder = File(storageRootPath, destFolderName).absolutePath,
        conflictPolicy = ConflictPolicy.RENAME,
      )

    return listOf(
      rule(
        name = "APKs",
        destFolderName = "APKS",
        extensions = setOf("apk", "xapk", "apks", "aab"),
      ),
      rule(
        name = "PDFs",
        destFolderName = "Documents",
        extensions =
          setOf(
            "pdf",
            "doc",
            "docx",
            "txt",
            "md",
            "rtf",
            "csv",
            "xls",
            "xlsx",
            "ppt",
            "pptx",
            "odt",
            "ods",
            "odp",
            "epub",
          ),
      ),
      rule(
        name = "Backups",
        destFolderName = "Backup files",
        extensions = setOf("bak", "nlb"),
      ),
      rule(
        name = "Music",
        destFolderName = "Music",
        extensions =
          setOf(
            "mp3",
            "wav",
            "flac",
            "aac",
            "ogg",
            "m4a",
            "opus",
            "wma",
            "mid",
            "midi",
            "amr",
            "3gp",
            "aiff",
            "alac",
          ),
      ),
      rule(
        name = "Archive",
        destFolderName = "Archive",
        extensions = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz"),
      ),
      rule(
        name = "Images",
        destFolderName = "Pictures",
        extensions =
          setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "svg", "dng"),
      ),
      rule(
        name = "Notes",
        destFolderName = "Notes",
        extensions = setOf("txt", "md", "rtf", "markdown", "org", "log", "nfo"),
      ),
      rule(
        name = "Videos",
        destFolderName = "Videos",
        extensions = setOf("mp4", "mkv", "avi", "mov", "webm", "3gp", "m4v", "flv", "wmv", "ts"),
      ),
    )
  }
}
