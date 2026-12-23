package com.example.filecommander.ai

import java.util.Locale

/** Maps file extensions to fallback organization categories when AI cannot classify a file. */
object LocalFallback {
  private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
  private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "avi", "mov", "webm", "3gp", "m4v")
  private val AUDIO_EXTENSIONS = setOf("mp3", "wav", "flac", "aac", "ogg", "m4a", "opus")
  private val DOCUMENT_EXTENSIONS =
    setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "rtf", "csv")
  private val ARCHIVE_EXTENSIONS = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz")
  private val INSTALLER_EXTENSIONS = setOf("apk", "xapk", "apks", "aab")

  fun suggestCategory(fileName: String): String {
    val cleanName = fileName.trim()
    val dotIndex = cleanName.lastIndexOf('.')
    if (dotIndex <= 0 || dotIndex == cleanName.lastIndex) {
      return "Other"
    }
    val extension = cleanName.substring(dotIndex + 1).lowercase(Locale.ROOT)
    return when (extension) {
      in IMAGE_EXTENSIONS -> "Images"
      in VIDEO_EXTENSIONS -> "Videos"
      in AUDIO_EXTENSIONS -> "Audio"
      in DOCUMENT_EXTENSIONS -> "Documents"
      in ARCHIVE_EXTENSIONS -> "Archives"
      in INSTALLER_EXTENSIONS -> "Installers"
      else -> "Other"
    }
  }
}
