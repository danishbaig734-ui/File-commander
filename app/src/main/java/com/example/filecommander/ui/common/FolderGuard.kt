package com.example.filecommander.ui.common

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import com.example.filecommander.ai.trash.TrashManager
import com.example.filecommander.engine.ops.TRASH_DIR_NAME
import java.io.File
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Blocks selection and manipulation of forbidden Android storage paths such as filesystem/storage
 * roots and scoped-storage restricted `Android/data` and `Android/obb` directories.
 */
object FolderGuard {
  const val REASON_ROOT =
    "Choose a specific folder inside storage, not the storage root."
  const val REASON_ROOT_PICKER =
    "Cannot select storage root — open a folder like Download or Documents."
  const val REASON_ANDROID_RESTRICTED =
    "Android restricts access to Android/data and Android/obb."
  const val REASON_ANDROID_RESTRICTED_PICKER =
    "Android blocks access to Android/data and Android/obb."
  const val REASON_TRASH_FOLDER =
    "Cannot select the Trash folder as a working folder."
  const val REASON_TRASH_FOLDER_PICKER =
    "Trash folder cannot be selected as a working folder."

  data class CheckResult(
    val allowed: Boolean,
    val reason: String? = null,
    val isRootViolation: Boolean = false,
    val isAndroidRestricted: Boolean = false,
    val isTrashFolder: Boolean = false,
  )

  @Volatile private var registeredRoots: Set<Path> = emptySet()

  /** Discovers additional mount roots from [StorageManager] and external media directories. */
  fun registerStorageRoots(context: Context) {
    val discovered = mutableSetOf<Path>()

    runCatching {
      val extDir = Environment.getExternalStorageDirectory()
      if (extDir != null) {
        discovered.add(normalize(extDir.toPath()))
      }
    }

    runCatching {
      val storageManager = context.getSystemService(StorageManager::class.java)
      if (storageManager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        storageManager.storageVolumes.forEach { volume ->
          volume.directory?.let { dir -> discovered.add(normalize(dir.toPath())) }
        }
      }
    }

    runCatching {
      context.externalMediaDirs?.forEach { mediaDir ->
        // Typical shape: <root>/Android/media/<package>
        val pkgParent = mediaDir?.parentFile?.parentFile?.parentFile
        if (pkgParent != null) {
          discovered.add(normalize(pkgParent.toPath()))
        }
      }
    }

    if (discovered.isNotEmpty()) {
      registeredRoots = registeredRoots + discovered
    }
  }

  /** Registers explicit roots (primarily for isolated unit tests). */
  internal fun setRegisteredRootsForTest(roots: Set<Path>) {
    registeredRoots = roots.map { normalize(it) }.toSet()
  }

  fun check(file: File): CheckResult = check(file.toPath())

  fun check(pathString: String): CheckResult {
    if (pathString.isBlank()) {
      return CheckResult(allowed = false, reason = REASON_ROOT, isRootViolation = true)
    }
    return runCatching { check(Paths.get(pathString)) }
      .getOrElse { CheckResult(allowed = false, reason = REASON_ROOT, isRootViolation = true) }
  }

  fun check(path: Path): CheckResult = check(path, collectStorageRoots())

  fun check(path: Path, storageRoots: Set<Path>): CheckResult {
    val normalized = normalize(path)
    val rawString = normalized.toString().replace('\\', '/').trimEnd('/').ifEmpty { "/" }

    // a) Filesystem / generic storage mount roots
    if (
      rawString == "/" ||
        rawString.equals("/storage", ignoreCase = true) ||
        rawString.equals("/sdcard", ignoreCase = true) ||
        rawString.equals("/storage/emulated", ignoreCase = true)
    ) {
      return CheckResult(allowed = false, reason = REASON_ROOT, isRootViolation = true)
    }

    val segments = pathSegments(normalized)

    // /storage/emulated/<userId> (e.g. /storage/emulated/0)
    if (
      segments.size == 3 &&
        segments[0].equals("storage", ignoreCase = true) &&
        segments[1].equals("emulated", ignoreCase = true) &&
        segments[2].all { it.isDigit() }
    ) {
      return CheckResult(allowed = false, reason = REASON_ROOT, isRootViolation = true)
    }

    // b) Exact match against any known external storage root
    if (storageRoots.any { root -> normalize(root) == normalized }) {
      return CheckResult(allowed = false, reason = REASON_ROOT, isRootViolation = true)
    }

    // c) Equals or is inside any .../Android/data or .../Android/obb (case-insensitive)
    for (i in 0 until segments.size - 1) {
      if (
        segments[i].equals("android", ignoreCase = true) &&
          (segments[i + 1].equals("data", ignoreCase = true) ||
            segments[i + 1].equals("obb", ignoreCase = true))
      ) {
        return CheckResult(
          allowed = false,
          reason = REASON_ANDROID_RESTRICTED,
          isAndroidRestricted = true,
        )
      }
    }

    // d) Unified trash folder or any storageRoot/.filecommander_trash (and anything inside it)
    val unifiedTrashRoot = TrashManager.getUnifiedTrashRootOrNull()
    val storageTrashRoots = storageRoots.map { normalize(it).resolve(TRASH_DIR_NAME).normalize() }
    val matchesTrash =
      (unifiedTrashRoot != null && normalized.startsWith(unifiedTrashRoot)) ||
        storageTrashRoots.any { trashRoot -> normalized.startsWith(trashRoot) } ||
        segments.any { it.equals(TRASH_DIR_NAME, ignoreCase = true) }
    if (matchesTrash) {
      return CheckResult(
        allowed = false,
        reason = REASON_TRASH_FOLDER,
        isTrashFolder = true,
      )
    }

    return CheckResult(allowed = true)
  }

  /** Returns picker-specific inline warning wording for a rejected [CheckResult]. */
  fun pickerWarningFor(result: CheckResult): String? =
    when {
      result.allowed -> null
      result.isTrashFolder -> REASON_TRASH_FOLDER_PICKER
      result.isAndroidRestricted -> REASON_ANDROID_RESTRICTED_PICKER
      result.isRootViolation -> REASON_ROOT_PICKER
      else -> result.reason
    }

  private fun collectStorageRoots(): Set<Path> {
    val roots = mutableSetOf<Path>()
    roots.addAll(registeredRoots)
    runCatching {
      val extDir = Environment.getExternalStorageDirectory()
      if (extDir != null) {
        roots.add(normalize(extDir.toPath()))
      }
    }
    return roots
  }

  private fun normalize(path: Path): Path =
    runCatching { path.toAbsolutePath().normalize() }.getOrElse { path.normalize() }

  private fun pathSegments(path: Path): List<String> =
    (0 until path.nameCount).map { idx -> path.getName(idx).toString() }
}
