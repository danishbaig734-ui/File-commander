package com.example.filecommander.tile

import android.Manifest
import android.annotation.SuppressLint
import android.app.ForegroundServiceStartNotAllowedException
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.filecommander.MainActivity
import com.example.filecommander.engine.ExecutionState
import com.example.filecommander.engine.ExecutionTracker
import com.example.filecommander.permissions.PermissionManager
import com.example.filecommander.service.FileManagementService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Quick Settings tile allowing users to start or cancel File Commander runs directly from the
 * notification shade. Reflects live [ExecutionTracker.state].
 *
 * Long-press handling is routed by Android SystemUI directly to [MainActivity] via the
 * `android.service.quicksettings.action.QS_TILE_PREFERENCES` intent-filter in AndroidManifest.xml
 * because [TileService] does not provide an `onLongClick()` callback in the Android SDK.
 */
class TileRunnerService : TileService() {

  private var listenScope: CoroutineScope? = null

  override fun onStartListening() {
    super.onStartListening()
    updateTile(ExecutionTracker.state.value)

    listenScope?.cancel()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    listenScope = scope
    scope.launch {
      ExecutionTracker.state.collect { state -> updateTile(state) }
    }
  }

  override fun onStopListening() {
    listenScope?.cancel()
    listenScope = null
    super.onStopListening()
  }

  override fun onDestroy() {
    listenScope?.cancel()
    listenScope = null
    super.onDestroy()
  }

  override fun onClick() {
    super.onClick()
    val runClick = { handleTileClick() }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && isLocked) {
      unlockAndRun(runClick)
    } else {
      runClick()
    }
  }

  private fun handleTileClick() {
    val permissionManager = PermissionManager(this)
    if (!permissionManager.isAllFilesAccessGranted()) {
      Toast.makeText(
        this,
        getString(R.string.tile_grant_access_toast),
        Toast.LENGTH_SHORT,
      ).show()
      openAppFromTile(createMainActivityIntent(showOnboarding = true))
      updateTile()
      return
    }

    val currentState = ExecutionTracker.state.value
    if (currentState is ExecutionState.Running) {
      FileManagementService.cancel(this)
    } else {
      try {
        FileManagementService.start(this)
      } catch (e: IllegalStateException) {
        if (
          Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            e is ForegroundServiceStartNotAllowedException
        ) {
          openAppFromTile(createMainActivityIntent(autoStartRun = true))
        } else {
          postOpenAppToRunNotification()
        }
      }
    }

    updateTile()
  }

  private fun updateTile(state: ExecutionState = ExecutionTracker.state.value) {
    val tile = qsTile ?: return
    when (state) {
      is ExecutionState.Running -> {
        tile.state = Tile.STATE_ACTIVE
        tile.label = getString(R.string.tile_label_stop)
        val subtitle = getString(R.string.tile_subtitle_running)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          tile.subtitle = subtitle
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
          tile.stateDescription = subtitle
        }
      }

      is ExecutionState.Idle,
      is ExecutionState.Finished,
      is ExecutionState.Error -> {
        tile.state = Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_label_default)
        val subtitle = getString(R.string.tile_subtitle_idle)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          tile.subtitle = subtitle
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
          tile.stateDescription = subtitle
        }
      }
    }
    tile.updateTile()
  }

  private fun createMainActivityIntent(
    showOnboarding: Boolean = false,
    autoStartRun: Boolean = false,
  ): Intent =
    Intent(this, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
      if (showOnboarding) {
        putExtra(EXTRA_SHOW_ONBOARDING, true)
      }
      if (autoStartRun) {
        putExtra(EXTRA_AUTO_START_RUN, true)
      }
    }

  private fun openAppFromTile(intent: Intent) {
    if (Build.VERSION.SDK_INT >= 34) {
      val pendingIntent =
        PendingIntent.getActivity(
          this,
          0,
          intent,
          PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
      startActivityAndCollapse(pendingIntent)
    } else {
      @Suppress("DEPRECATION")
      startActivityAndCollapse(intent)
    }
  }

  @SuppressLint("MissingPermission")
  private fun postOpenAppToRunNotification() {
    val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val channel =
      NotificationChannel(
        FileManagementService.CHANNEL_RESULTS,
        getString(R.string.notification_channel_results_name),
        NotificationManager.IMPORTANCE_DEFAULT,
      ).apply { description = getString(R.string.notification_channel_results_desc) }
    notificationManager.createNotificationChannel(channel)

    if (
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
          PackageManager.PERMISSION_GRANTED
    ) {
      return
    }

    val pendingIntent =
      PendingIntent.getActivity(
        this,
        REQUEST_OPEN_APP_FALLBACK,
        createMainActivityIntent(),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val notification =
      NotificationCompat.Builder(this, FileManagementService.CHANNEL_RESULTS)
        .setSmallIcon(R.drawable.ic_stat_file_commander)
        .setContentTitle(getString(R.string.tile_fallback_title))
        .setContentText(getString(R.string.tile_fallback_body))
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setContentIntent(pendingIntent)
        .build()

    try {
      NotificationManagerCompat.from(this).notify(NOTIFICATION_ID_TILE_FALLBACK, notification)
    } catch (_: SecurityException) {
      // Ignore if notification permission was revoked.
    }
  }

  companion object {
    const val EXTRA_SHOW_ONBOARDING = "show_onboarding"
    const val EXTRA_AUTO_START_RUN = "auto_start_run"
    private const val REQUEST_OPEN_APP_FALLBACK = 3002
    private const val NOTIFICATION_ID_TILE_FALLBACK = 1003
  }
}
