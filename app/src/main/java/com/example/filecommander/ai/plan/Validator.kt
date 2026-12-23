package com.example.filecommander.ai.plan

import com.example.filecommander.ai.FileEntry
import com.example.filecommander.ai.LocalFallback
import java.nio.file.Path
import java.util.Locale

/** Result of sanitizing an AI-suggested `newName` against the original file's extension. */
data class SanitizedName(
  val base: String,
  val extensionChanged: Boolean,
)

/**
 * Pure Kotlin validator that sanitizes and enforces safety invariants on AI-generated plans.
 *
 * Performs zero filesystem mutations.
 */
object Validator {
  private val ILLEGAL_NAME_CHARS = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]")
  private val MULTI_WHITESPACE = Regex("\\s+")
  private val WINDOWS_DRIVE_PREFIX = Regex("^[A-Za-z]:.*")
  private const val MAX_EXTENSION_LENGTH = 10

  fun validate(
    root: Path,
    entries: List<FileEntry>,
    summary: String,
    rawFolders: List<String>,
    rawActions: List<RawPlanAction>,
    rawUnrecognized: List<RawUnrecognized>,
    failedBatches: List<Int> = emptyList(),
    rawFolderNotes: List<RawFolderNote> = emptyList(),
    rawFolderCaptions: List<RawFolderNote> = emptyList(),
    existingCaptions: Map<String, String> = emptyMap(),
  ): AiPlan {
    val entriesById = entries.associateBy { it.id }
    val seenActionIds = mutableSetOf<Int>()
    val validActions = mutableListOf<PlanAction>()
    val rejections = mutableListOf<PlanRejection>()

    for (raw in rawActions) {
      val id = raw.id
      val entry = id?.let { entriesById[it] }
      if (id == null || entry == null) {
        rejections.add(PlanRejection(id, raw.toString(), "Unknown file id"))
        continue
      }
      if (!seenActionIds.add(id)) {
        rejections.add(PlanRejection(id, raw.toString(), "Duplicate action for file id"))
        continue
      }

      val actionType = parseActionType(raw.action)
      if (actionType == null) {
        rejections.add(PlanRejection(id, raw.toString(), "Invalid action type"))
        continue
      }

      val cleanReason = raw.reason?.trim()?.takeIf { it.isNotEmpty() }
      val originalFileName = entry.path.fileName?.toString() ?: entry.relativePath.substringAfterLast('/')

      when (actionType) {
        ActionType.KEEP -> {
          validActions.add(
            PlanAction(
              fileId = id,
              type = ActionType.KEEP,
              reason = cleanReason,
              fromAi = true,
            )
          )
        }

        ActionType.TRASH -> {
          validActions.add(
            PlanAction(
              fileId = id,
              type = ActionType.TRASH,
              reason = cleanReason,
              fromAi = true,
            )
          )
        }

        ActionType.RENAME -> {
          val sanitized = sanitizeNewNameBase(raw.newName, originalFileName)
          if (sanitized == null) {
            rejections.add(PlanRejection(id, raw.toString(), "Invalid or empty newName"))
            continue
          }
          validActions.add(
            PlanAction(
              fileId = id,
              type = ActionType.RENAME,
              newNameBase = sanitized.base,
              reason = cleanReason,
              extensionChanged = sanitized.extensionChanged,
              fromAi = true,
            )
          )
        }

        ActionType.MOVE -> {
          val safeDest = sanitizeDestination(root, raw.dest)
          if (safeDest == null) {
            rejections.add(PlanRejection(id, raw.toString(), "Invalid or unsafe destination path"))
            continue
          }
          val sanitized =
            if (!raw.newName.isNullOrBlank()) {
              sanitizeNewNameBase(raw.newName, originalFileName)
            } else {
              null
            }
          validActions.add(
            PlanAction(
              fileId = id,
              type = ActionType.MOVE,
              destRelative = safeDest,
              newNameBase = sanitized?.base,
              reason = cleanReason,
              extensionChanged = sanitized?.extensionChanged ?: false,
              fromAi = true,
            )
          )
        }
      }
    }

    val dedupedFolders = LinkedHashSet<String>()
    val validatedCaptions = linkedMapOf<String, String>()

    // 1. Seed with existing FolderNoteStore captions (normalized by note key)
    val normalizedExisting = linkedMapOf<String, String>()
    for ((rawPath, rawCaption) in existingCaptions) {
      val clean = com.example.filecommander.util.FolderNoteStore.sanitizeCaption(rawCaption) ?: continue
      val key = com.example.filecommander.util.PathTokens.toNoteKey(rawPath, root) ?: rawPath
      normalizedExisting[key] = clean
    }

    // 2. Collect folders from rawFolders (strings) and rawFolderNotes (objects with captions)
    for (folder in rawFolders) {
      sanitizeDestination(root, folder)?.let { dedupedFolders.add(it) }
    }
    for (note in rawFolderNotes) {
      val safePath = sanitizeDestination(root, note.path) ?: continue
      dedupedFolders.add(safePath)
      val key = com.example.filecommander.util.PathTokens.toNoteKey(safePath, root) ?: safePath
      val cleanCaption = com.example.filecommander.util.FolderNoteStore.sanitizeCaption(note.caption)
      if (cleanCaption != null) {
        validatedCaptions[key] = cleanCaption
      }
    }

    // 3. Merge explicit folderCaptions[] entries
    for (note in rawFolderCaptions) {
      val safePath = sanitizeDestination(root, note.path) ?: continue
      val key = com.example.filecommander.util.PathTokens.toNoteKey(safePath, root) ?: safePath
      val cleanCaption = com.example.filecommander.util.FolderNoteStore.sanitizeCaption(note.caption) ?: continue
      if (key !in validatedCaptions) {
        validatedCaptions[key] = cleanCaption
      }
    }

    // 4. Add move action destinations
    for (action in validActions) {
      if (action.type == ActionType.MOVE && !action.destRelative.isNullOrEmpty()) {
        dedupedFolders.add(action.destRelative)
      }
    }

    // 5. Ensure every folder has a caption: AI caption -> existing FolderNoteStore caption -> fallback
    for (folder in dedupedFolders) {
      val key = com.example.filecommander.util.PathTokens.toNoteKey(folder, root) ?: folder
      if (key !in validatedCaptions) {
        validatedCaptions[key] =
          normalizedExisting[key]
            ?: com.example.filecommander.util.FolderNoteStore.fallbackCaption(folder)
      }
    }

    val seenUnrecognizedIds = mutableSetOf<Int>()
    val validUnrecognized = mutableListOf<Unrecognized>()
    for (item in rawUnrecognized) {
      val id = item.id ?: continue
      val entry = entriesById[id] ?: continue
      if (!seenUnrecognizedIds.add(id)) continue
      val fileName = entry.path.fileName?.toString() ?: entry.relativePath.substringAfterLast('/')
      validUnrecognized.add(
        Unrecognized(
          fileId = id,
          reason = item.reason?.trim()?.takeIf { it.isNotEmpty() },
          fallbackCategory = LocalFallback.suggestCategory(fileName),
        )
      )
    }

    val actionIds = validActions.map { it.fileId }.toSet()
    val unrecognizedIds = validUnrecognized.map { it.fileId }.toSet()
    val unmentioned =
      entries.map { it.id }.filter { id -> id !in actionIds && id !in unrecognizedIds }

    return AiPlan(
      root = root,
      summary = summary.trim(),
      folders = dedupedFolders.toList(),
      actions = validActions,
      unrecognized = validUnrecognized,
      unmentioned = unmentioned,
      rejections = rejections,
      failedBatches = failedBatches.distinct().sorted(),
      folderCaptions = validatedCaptions,
    )
  }

  /**
   * Resolves a destination string (`Documents/Invoices`, `{STORAGE}/PDFs`, or an absolute path
   * under external storage) to a safe normalized [Path].
   *
   * Rejects:
   * - blank strings, control chars, Windows drive prefixes, empty/`.`/`..` segments
   * - exact `{STORAGE}` or external storage root itself
   * - absolute paths outside external storage root
   * - unified trash root and anything inside it
   * - the hidden folder captions file (`<storageRoot>/.filecommander_folders.json`)
   * - hidden dot-folders under storage/selected root
   * - anything rejected by [com.example.filecommander.ui.common.FolderGuard] (`Android/data`, `Android/obb`, etc.)
   */
  fun resolveDestination(root: Path, rawDest: String?): Path? {
    val trimmed = rawDest?.trim() ?: return null
    if (trimmed.isEmpty() || trimmed.any { it.code < 0x20 }) {
      return null
    }
    val normalizedSlashes = trimmed.replace('\\', '/')
    if (WINDOWS_DRIVE_PREFIX.matches(normalizedSlashes)) {
      return null
    }
    val withoutTrailingSlash =
      if (normalizedSlashes.length > 1 && normalizedSlashes.endsWith("/")) {
        normalizedSlashes.dropLast(1)
      } else {
        normalizedSlashes
      }

    val normalizedRoot = root.toAbsolutePath().normalize()
    val storageRoot = com.example.filecommander.util.PathTokens.storageRootOrNull()
    val unifiedTrashRoot = com.example.filecommander.util.PathTokens.unifiedTrashRootOrNull()
    val notesFile = com.example.filecommander.util.PathTokens.folderNotesFileOrNull()

    val resolved: Path =
      try {
        when {
          withoutTrailingSlash == com.example.filecommander.util.PathTokens.STORAGE_TOKEN -> {
            return null
          }
          withoutTrailingSlash.startsWith("${com.example.filecommander.util.PathTokens.STORAGE_TOKEN}/") -> {
            val storage = storageRoot ?: return null
            val suffix = withoutTrailingSlash.removePrefix("${com.example.filecommander.util.PathTokens.STORAGE_TOKEN}/")
            val segments = suffix.split('/')
            if (segments.any { it.isEmpty() || it == "." || it == ".." }) {
              return null
            }
            val candidate = storage.resolve(segments.joinToString("/")).toAbsolutePath().normalize()
            if (!candidate.startsWith(storage) || candidate == storage) {
              return null
            }
            candidate
          }
          withoutTrailingSlash.startsWith("/") -> {
            val storage = storageRoot ?: return null
            val rawSegments = withoutTrailingSlash.removePrefix("/").split('/')
            if (rawSegments.any { it.isEmpty() || it == "." || it == ".." }) {
              return null
            }
            val candidate = java.nio.file.Paths.get(withoutTrailingSlash).toAbsolutePath().normalize()
            if (!candidate.startsWith(storage) || candidate == storage) {
              return null
            }
            candidate
          }
          else -> {
            val segments = withoutTrailingSlash.split('/')
            if (segments.any { it.isEmpty() || it == "." || it == ".." }) {
              return null
            }
            val candidate = normalizedRoot.resolve(segments.joinToString("/")).toAbsolutePath().normalize()
            if (!candidate.startsWith(normalizedRoot) || candidate == normalizedRoot) {
              return null
            }
            candidate
          }
        }
      } catch (_: Exception) {
        return null
      }

    if (storageRoot != null && resolved == storageRoot) return null
    if (unifiedTrashRoot != null && resolved.startsWith(unifiedTrashRoot)) return null
    if (notesFile != null && (resolved == notesFile || resolved.startsWith(notesFile))) return null

    // Reject hidden dot-folders under the effective root boundary (not JUnit temp ancestors).
    val relForHiddenCheck: Path? =
      when {
        storageRoot != null && resolved.startsWith(storageRoot) -> storageRoot.relativize(resolved)
        resolved.startsWith(normalizedRoot) -> normalizedRoot.relativize(resolved)
        else -> null
      }
    if (relForHiddenCheck != null) {
      for (i in 0 until relForHiddenCheck.nameCount) {
        if (relForHiddenCheck.getName(i).toString().startsWith(".")) {
          return null
        }
      }
    }

    val guardCheck = com.example.filecommander.ui.common.FolderGuard.check(resolved)
    if (!guardCheck.allowed) {
      return null
    }

    return resolved
  }

  /**
   * Validates and canonicalizes a destination string for AI plans and review UI:
   * - `{STORAGE}/...` inputs stay tokenized (`{STORAGE}/...`)
   * - relative inputs stay relative to [root]
   * - absolute inputs inside [root] become relative; outside [root] under storage become `{STORAGE}/...`
   */
  fun sanitizeDestination(root: Path, rawDest: String?): String? {
    val resolved = resolveDestination(root, rawDest) ?: return null
    val trimmed = rawDest?.trim()?.replace('\\', '/') ?: return null
    val normalizedRoot = root.toAbsolutePath().normalize()
    return when {
      com.example.filecommander.util.PathTokens.isTokenized(trimmed) -> {
        com.example.filecommander.util.PathTokens.toTokenized(resolved)
      }
      trimmed.startsWith("/") -> {
        if (resolved.startsWith(normalizedRoot) && resolved != normalizedRoot) {
          normalizedRoot.relativize(resolved).toString().replace('\\', '/').trim('/')
        } else {
          com.example.filecommander.util.PathTokens.toTokenized(resolved)
        }
      }
      else -> {
        normalizedRoot.relativize(resolved).toString().replace('\\', '/').trim('/')
      }
    }
  }

  /**
   * Validates and normalizes a strictly relative destination directory path beneath [root].
   * Returns `null` if blank, tokenized, absolute, contains empty segments, contains `.` or `..`,
   * points to trash/hidden/notes paths, or escapes [root].
   */
  fun sanitizeDestRelative(root: Path, rawDest: String?): String? {
    val trimmed = rawDest?.trim() ?: return null
    if (trimmed.isEmpty() || trimmed.any { it.code < 0x20 }) {
      return null
    }
    val normalizedSlashes = trimmed.replace('\\', '/')
    if (
      normalizedSlashes.startsWith("/") ||
        WINDOWS_DRIVE_PREFIX.matches(normalizedSlashes) ||
        com.example.filecommander.util.PathTokens.isTokenized(normalizedSlashes)
    ) {
      return null
    }
    val resolved = resolveDestination(root, normalizedSlashes) ?: return null
    val normalizedRoot = root.toAbsolutePath().normalize()
    return if (resolved.startsWith(normalizedRoot) && resolved != normalizedRoot) {
      normalizedRoot.relativize(resolved).toString().replace('\\', '/').trim('/')
    } else {
      null
    }
  }

  /**
   * Splits [fileName] into `(base, extensionWithDot)` where the extension is only recognized if
   * it appears after the last dot (not at index 0) and is 1–10 ASCII alphanumeric characters.
   */
  fun splitNameAndExtension(fileName: String): Pair<String, String> {
    val lastDot = fileName.lastIndexOf('.')
    if (lastDot <= 0 || lastDot >= fileName.lastIndex) {
      return fileName to ""
    }
    val ext = fileName.substring(lastDot + 1)
    return if (
      ext.length in 1..MAX_EXTENSION_LENGTH && ext.all { it.isAsciiAlphanumeric() }
    ) {
      fileName.substring(0, lastDot) to ".$ext"
    } else {
      fileName to ""
    }
  }

  /**
   * Sanitizes an AI-suggested `newName` while always preserving the original file extension.
   * Sets [SanitizedName.extensionChanged] to `true` when the AI suggested a different extension.
   */
  fun sanitizeNewNameBase(rawNewName: String?, originalFileName: String): SanitizedName? {
    val originalExt = splitNameAndExtension(originalFileName).second
    val cleaned =
      cleanNameFragment(rawNewName ?: return null)
    if (cleaned.isEmpty()) {
      return null
    }

    val (candidateBase, candidateExt) = splitNameAndExtension(cleaned)
    val extensionChanged: Boolean
    val rawBase: String

    when {
      candidateExt.isNotEmpty() &&
        originalExt.isNotEmpty() &&
        candidateExt.equals(originalExt, ignoreCase = true) -> {
        rawBase = candidateBase
        extensionChanged = false
      }

      candidateExt.isNotEmpty() &&
        !candidateExt.equals(originalExt, ignoreCase = true) -> {
        rawBase = candidateBase
        extensionChanged = true
      }

      else -> {
        rawBase = cleaned
        extensionChanged = false
      }
    }

    val finalBase = cleanNameFragment(rawBase)
    return if (finalBase.isEmpty()) {
      null
    } else {
      SanitizedName(base = finalBase, extensionChanged = extensionChanged)
    }
  }

  /** Combines a sanitized base name with the original file's preserved extension. */
  fun finalFileName(newNameBase: String, originalFileName: String): String {
    val (_, originalExt) = splitNameAndExtension(originalFileName)
    return "$newNameBase$originalExt"
  }

  private fun cleanNameFragment(input: String): String =
    input
      .trim()
      .replace(ILLEGAL_NAME_CHARS, "")
      .replace(MULTI_WHITESPACE, " ")
      .trimEnd('.', ' ')
      .trimStart()

  private fun parseActionType(raw: String?): ActionType? =
    when (raw?.trim()?.lowercase(Locale.ROOT)) {
      "move" -> ActionType.MOVE
      "rename" -> ActionType.RENAME
      "trash" -> ActionType.TRASH
      "keep" -> ActionType.KEEP
      else -> null
    }

  private fun Char.isAsciiAlphanumeric(): Boolean =
    this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'
}
