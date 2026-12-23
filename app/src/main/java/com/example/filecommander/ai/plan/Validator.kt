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
          val safeDest = sanitizeDestRelative(root, raw.dest)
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
    for (folder in rawFolders) {
      sanitizeDestRelative(root, folder)?.let { dedupedFolders.add(it) }
    }
    for (action in validActions) {
      if (action.type == ActionType.MOVE && !action.destRelative.isNullOrEmpty()) {
        dedupedFolders.add(action.destRelative)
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
    )
  }

  /**
   * Validates and normalizes a relative destination directory path beneath [root].
   * Returns `null` if blank, absolute, contains empty segments, contains `.` or `..`, or
   * escapes [root].
   */
  fun sanitizeDestRelative(root: Path, rawDest: String?): String? {
    val trimmed = rawDest?.trim() ?: return null
    if (trimmed.isEmpty() || trimmed.contains('\u0000')) {
      return null
    }
    val normalizedSlashes = trimmed.replace('\\', '/')
    if (normalizedSlashes.startsWith("/") || WINDOWS_DRIVE_PREFIX.matches(normalizedSlashes)) {
      return null
    }
    val withoutTrailingSlash =
      if (normalizedSlashes.length > 1 && normalizedSlashes.endsWith("/")) {
        normalizedSlashes.dropLast(1)
      } else {
        normalizedSlashes
      }
    val segments = withoutTrailingSlash.split('/')
    if (segments.any { it.isEmpty() || it == "." || it == ".." }) {
      return null
    }

    val candidate = segments.joinToString("/")
    return try {
      val normalizedRoot = root.toAbsolutePath().normalize()
      val resolved = normalizedRoot.resolve(candidate).normalize()
      if (resolved.startsWith(normalizedRoot) && resolved != normalizedRoot) {
        candidate
      } else {
        null
      }
    } catch (_: Exception) {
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
