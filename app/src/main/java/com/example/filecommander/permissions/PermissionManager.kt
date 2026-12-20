package com.example.filecommander.permissions

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.result.ActivityResultLauncher
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Snapshot of runtime and special-access permissions required by File Commander.
 */
data class PermissionState(
  val allFilesGranted: Boolean,
  val notificationsGranted: Boolean,
  val requiresAllFilesSpecialAccess: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R,
  val requiresNotificationRuntimePermission: Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
  val notificationDeniedOnce: Boolean = false,
  val settingsLaunchFailed: Boolean = false,
) {
  val canContinue: Boolean
    get() = allFilesGranted

  val isFullyConfigured: Boolean
    get() = allFilesGranted && notificationsGranted
}

/**
 * Centralizes checking, requesting, and observing All Files Access and notification permissions.
 */
class PermissionManager(context: Context) {
  private val appContext: Context = context.applicationContext

  private val _state = MutableStateFlow(readCurrentState())
  val state: StateFlow<PermissionState> = _state.asStateFlow()

  private var notificationDeniedOnce = false
  private var settingsLaunchFailed = false

  /** Re-evaluates all permission states and emits the latest snapshot. */
  fun refresh() {
    _state.value = readCurrentState()
  }

  /**
   * Checks whether All Files Access is granted.
   * On Android 11+ (API 30+), delegates to [Environment.isExternalStorageManager].
   * On Android 8–10 (API 26–29), verifies legacy external storage runtime permissions.
   */
  fun isAllFilesAccessGranted(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      Environment.isExternalStorageManager()
    } else {
      val readGranted =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_EXTERNAL_STORAGE) ==
          PackageManager.PERMISSION_GRANTED
      val writeGranted =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
          PackageManager.PERMISSION_GRANTED
      readGranted && writeGranted
    }
  }

  /**
   * Checks whether notification posting is allowed.
   * On Android 13+ (API 33+), checks [Manifest.permission.POST_NOTIFICATIONS].
   * On older versions, checks whether app notifications are enabled in system settings.
   */
  fun isNotificationsGranted(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    } else {
      NotificationManagerCompat.from(appContext).areNotificationsEnabled()
    }
  }

  /**
   * Builds the system settings intent for granting All Files Access to this package.
   */
  fun createAllFilesAccessIntent(): Intent {
    val packageUri: Uri = "package:${appContext.packageName}".toUri()
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply { data = packageUri }
    } else {
      Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply { data = packageUri }
    }
  }

  /**
   * Opens the All Files Access settings screen with graceful fallbacks when an OEM ROM omits
   * the package-specific settings activity.
   */
  fun launchAllFilesAccessSettings(launcherContext: Context = appContext): Boolean {
    val candidates = buildList {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        add(
          Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
            data = "package:${appContext.packageName}".toUri()
          }
        )
        add(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
      }
      add(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
          data = "package:${appContext.packageName}".toUri()
        }
      )
    }

    for (intent in candidates) {
      if (launcherContext !is Activity) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      try {
        launcherContext.startActivity(intent)
        settingsLaunchFailed = false
        refresh()
        return true
      } catch (_: ActivityNotFoundException) {
        // Try the next fallback settings screen.
      } catch (_: SecurityException) {
        // Try the next fallback settings screen.
      }
    }

    settingsLaunchFailed = true
    refresh()
    return false
  }

  /** Launches the runtime notification permission prompt on Android 13+ (API 33+). */
  fun requestNotificationsPermission(launcher: ActivityResultLauncher<String>) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
      refresh()
    }
  }

  /** Opens system app notification settings when the user prefers manual management. */
  fun launchNotificationSettings(launcherContext: Context = appContext): Boolean {
    val intent =
      Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, appContext.packageName)
        if (launcherContext !is Activity) {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      }
    return try {
      launcherContext.startActivity(intent)
      true
    } catch (_: ActivityNotFoundException) {
      false
    }
  }

  /** Legacy storage permissions used when running on Android 8–10 (API 26–29). */
  fun legacyStoragePermissions(): Array<String> =
    arrayOf(
      Manifest.permission.READ_EXTERNAL_STORAGE,
      Manifest.permission.WRITE_EXTERNAL_STORAGE,
    )

  /** Updates permission state after the POST_NOTIFICATIONS runtime request completes. */
  fun onNotificationPermissionResult(granted: Boolean) {
    notificationDeniedOnce = !granted
    refresh()
  }

  /** Updates permission state after legacy storage runtime request completes (API 26–29). */
  fun onLegacyStoragePermissionResult() {
    refresh()
  }

  private fun readCurrentState(): PermissionState {
    val allFiles = isAllFilesAccessGranted()
    val notifications = isNotificationsGranted()
    return PermissionState(
      allFilesGranted = allFiles,
      notificationsGranted = notifications,
      requiresAllFilesSpecialAccess = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R,
      requiresNotificationRuntimePermission =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
      notificationDeniedOnce = notificationDeniedOnce && !notifications,
      settingsLaunchFailed = settingsLaunchFailed,
    )
  }
}
