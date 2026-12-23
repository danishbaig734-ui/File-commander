package com.example.filecommander.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.filecommander.MainActivity
import com.example.filecommander.data.LastRunSummary
import com.example.filecommander.data.ServiceLocator
import com.example.filecommander.engine.ExecutionState
import com.example.filecommander.engine.ExecutionTracker
import com.example.filecommander.engine.FailedFileDetail
import com.example.filecommander.engine.FileResult
import com.example.filecommander.engine.compileRule
import com.example.filecommander.engine.execute
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Foreground service running enabled file-organization rules on [Dispatchers.IO] while holding a
 * timeout-bounded partial WakeLock and reporting live progress through [ExecutionTracker] and
 * system notifications.
 */
class FileManagementService : Service() {

  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val cancelRequested = AtomicBoolean(false)

  @Volatile private var executionJob: Job? = null
  private var wakeLock: PowerManager.WakeLock? = null

  override fun onCreate() {
    super.onCreate()
    ServiceLocator.init(applicationContext)
    createNotificationChannels()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_CANCEL) {
      cancelRequested.set(true)
      if (executionJob?.isActive != true) {
        stopSelf()
      }
      return START_NOT_STICKY
    }

    // Ignore duplicate start commands while a run is already active.
    if (executionJob?.isActive == true) {
      return START_NOT_STICKY
    }

    cancelRequested.set(false)

    val initialState =
      ExecutionState.Running(
        total = 0,
        completed = 0,
        currentFile = getString(R.string.notification_scanning),
        moved = 0,
        skipped = 0,
        failed = 0,
        ruleName = getString(R.string.app_name),
      )

    // 1. Enter foreground immediately with a valid progress notification.
    val initialNotification = buildProgressNotification(initialState)
    val foregroundServiceType =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
      } else {
        0
      }
    ServiceCompat.startForeground(
      this,
      PROGRESS_NOTIFICATION_ID,
      initialNotification,
      foregroundServiceType,
    )

    ExecutionTracker.state.value = initialState

    // 2. Acquire a partial WakeLock bounded to 30 minutes.
    acquireWakeLock()

    // 3. Load enabled rules, compile them, and execute off the main thread.
    executionJob =
      serviceScope.launch {
        try {
          val enabledRules = ServiceLocator.ruleRepository.rules.first().filter { it.enabled }
          val compiledRules = enabledRules.map { compileRule(it) }
          val failedFiles = mutableListOf<FailedFileDetail>()

          val summary =
            execute(
              compiledRules = compiledRules,
              onProgress = { progress ->
                val runningState =
                  ExecutionState.Running(
                    total = progress.total,
                    completed = progress.completed,
                    currentFile = progress.currentFile,
                    moved = progress.moved,
                    skipped = progress.skipped,
                    failed = progress.failed,
                    ruleName = progress.ruleName,
                    foldersDeleted = progress.foldersDeleted,
                  )
                ExecutionTracker.state.value = runningState
                notifySafely(PROGRESS_NOTIFICATION_ID, buildProgressNotification(runningState))
              },
              onFileResult = { result ->
                if (result is FileResult.Failed && failedFiles.size < MAX_CAPTURED_FAILURES) {
                  failedFiles.add(
                    FailedFileDetail(path = result.source.toString(), reason = result.error)
                  )
                }
              },
              isCancelled = { cancelRequested.get() },
            )

          val finishedAt = System.currentTimeMillis()
          val finishedState =
            ExecutionState.Finished(
              total = summary.total,
              moved = summary.moved,
              skipped = summary.skipped,
              failed = summary.failed,
              durationMs = summary.durationMs,
              cancelled = summary.cancelled,
              failedFiles = failedFiles.toList(),
              finishedAtEpochMillis = finishedAt,
              foldersDeleted = summary.foldersDeleted,
            )
          ServiceLocator.appPreferences.saveLastRunSummary(
            LastRunSummary(
              total = summary.total,
              moved = summary.moved,
              skipped = summary.skipped,
              failed = summary.failed,
              durationMs = summary.durationMs,
              cancelled = summary.cancelled,
              finishedAtEpochMillis = finishedAt,
            )
          )
          ExecutionTracker.state.value = finishedState
          notifySafely(RESULT_NOTIFICATION_ID, buildCompletionNotification(finishedState))
        } catch (ce: CancellationException) {
          val current = ExecutionTracker.state.value
          if (current is ExecutionState.Running) {
            ExecutionTracker.state.value =
              ExecutionState.Finished(
                total = current.total,
                moved = current.moved,
                skipped = current.skipped,
                failed = current.failed,
                durationMs = 0L,
                cancelled = true,
                foldersDeleted = current.foldersDeleted,
              )
          }
          throw ce
        } catch (t: Throwable) {
          val message = t.message?.takeIf { it.isNotBlank() } ?: getString(R.string.engine_error_default)
          ExecutionTracker.state.value = ExecutionState.Error(message)
          notifySafely(RESULT_NOTIFICATION_ID, buildErrorNotification(message))
        } finally {
          releaseWakeLock()
          executionJob = null
          ServiceCompat.stopForeground(
            this@FileManagementService,
            ServiceCompat.STOP_FOREGROUND_REMOVE,
          )
          stopSelf(startId)
        }
      }

    return START_NOT_STICKY
  }

  override fun onDestroy() {
    cancelRequested.set(true)
    serviceScope.cancel()
    releaseWakeLock()
    super.onDestroy()
  }

  override fun onBind(intent: Intent?): IBinder? = null

  private fun acquireWakeLock() {
    val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
    val lock =
      wakeLock
        ?: powerManager
          .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
          .apply { setReferenceCounted(false) }
          .also { wakeLock = it }

    if (!lock.isHeld) {
      lock.acquire(WAKE_LOCK_TIMEOUT_MS)
    }
  }

  private fun releaseWakeLock() {
    val lock = wakeLock ?: return
    if (lock.isHeld) {
      lock.release()
    }
  }

  private fun createNotificationChannels() {
    val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    val progressChannel =
      NotificationChannel(
        CHANNEL_PROGRESS,
        getString(R.string.notification_channel_progress_name),
        NotificationManager.IMPORTANCE_LOW,
      ).apply {
        description = getString(R.string.notification_channel_progress_desc)
        setShowBadge(false)
      }

    val resultsChannel =
      NotificationChannel(
        CHANNEL_RESULTS,
        getString(R.string.notification_channel_results_name),
        NotificationManager.IMPORTANCE_DEFAULT,
      ).apply { description = getString(R.string.notification_channel_results_desc) }

    notificationManager.createNotificationChannel(progressChannel)
    notificationManager.createNotificationChannel(resultsChannel)
  }

  private fun buildProgressNotification(state: ExecutionState.Running): Notification {
    val contentText = formatTruncatedText("${state.ruleName} — ${state.currentFile}")
    val indeterminate = state.total == 0

    return NotificationCompat.Builder(this, CHANNEL_PROGRESS)
      .setSmallIcon(R.drawable.ic_stat_file_commander)
      .setContentTitle(getString(R.string.notification_moving_title))
      .setContentText(contentText)
      .setSubText(
        if (state.total > 0) "${state.completed}/${state.total}" else null
      )
      .setProgress(state.total.coerceAtLeast(0), state.completed.coerceAtLeast(0), indeterminate)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setCategory(NotificationCompat.CATEGORY_PROGRESS)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setContentIntent(createMainActivityPendingIntent())
      .addAction(
        0,
        getString(R.string.notification_action_cancel),
        createCancelPendingIntent(),
      )
      .build()
  }

  private fun buildCompletionNotification(state: ExecutionState.Finished): Notification {
    val title =
      if (state.cancelled) {
        getString(R.string.notification_cancelled_title)
      } else {
        getString(R.string.notification_finished_title)
      }
    val baseSummary =
      if (state.total == 0) {
        getString(R.string.notification_no_matches)
      } else {
        getString(
          R.string.notification_finished_summary,
          state.moved,
          state.skipped,
          state.failed,
        )
      }
    val summary =
      if (state.foldersDeleted > 0) {
        "$baseSummary • ${getString(R.string.folders_removed_count, state.foldersDeleted)}"
      } else {
        baseSummary
      }

    return NotificationCompat.Builder(this, CHANNEL_RESULTS)
      .setSmallIcon(R.drawable.ic_stat_file_commander)
      .setContentTitle(title)
      .setContentText(summary)
      .setAutoCancel(true)
      .setPriority(NotificationCompat.PRIORITY_DEFAULT)
      .setContentIntent(createMainActivityPendingIntent())
      .build()
  }

  private fun buildErrorNotification(message: String): Notification =
    NotificationCompat.Builder(this, CHANNEL_RESULTS)
      .setSmallIcon(R.drawable.ic_stat_file_commander)
      .setContentTitle(getString(R.string.notification_error_title))
      .setContentText(formatTruncatedText(message))
      .setAutoCancel(true)
      .setPriority(NotificationCompat.PRIORITY_DEFAULT)
      .setContentIntent(createMainActivityPendingIntent())
      .build()

  private fun createMainActivityPendingIntent(): PendingIntent {
    val launchIntent =
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    return PendingIntent.getActivity(
      this,
      REQUEST_OPEN_APP,
      launchIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
  }

  private fun createCancelPendingIntent(): PendingIntent {
    val cancelIntent =
      Intent(this, FileManagementService::class.java).apply { action = ACTION_CANCEL }
    return PendingIntent.getService(
      this,
      REQUEST_CANCEL,
      cancelIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
  }

  @SuppressLint("MissingPermission")
  private fun notifySafely(notificationId: Int, notification: Notification) {
    if (!canPostNotifications()) return
    try {
      NotificationManagerCompat.from(this).notify(notificationId, notification)
    } catch (_: SecurityException) {
      // Ignore if notification permission was revoked mid-run.
    }
  }

  private fun canPostNotifications(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    } else {
      NotificationManagerCompat.from(this).areNotificationsEnabled()
    }
  }

  private fun formatTruncatedText(raw: String, maxChars: Int = 80): String =
    if (raw.length <= maxChars) raw else raw.take(maxChars - 1) + "…"

  companion object {
    const val CHANNEL_PROGRESS = "file_commander_progress"
    const val CHANNEL_RESULTS = "results"

    const val ACTION_START = "com.example.filecommander.action.START_EXECUTION"
    const val ACTION_CANCEL = "com.example.filecommander.action.CANCEL_EXECUTION"

    private const val PROGRESS_NOTIFICATION_ID = 1001
    private const val RESULT_NOTIFICATION_ID = 1002
    private const val REQUEST_OPEN_APP = 2001
    private const val REQUEST_CANCEL = 2002

    private const val WAKE_LOCK_TAG = "filecommander:run"
    private const val WAKE_LOCK_TIMEOUT_MS = 30L * 60L * 1000L
    private const val MAX_CAPTURED_FAILURES = 100

    /** Starts [FileManagementService] in the foreground to run all enabled rules. */
    fun start(context: Context) {
      val intent = Intent(context, FileManagementService::class.java).apply { action = ACTION_START }
      ContextCompat.startForegroundService(context, intent)
    }

    /** Signals the running [FileManagementService] to cancel after the current file. */
    fun cancel(context: Context) {
      val intent =
        Intent(context, FileManagementService::class.java).apply { action = ACTION_CANCEL }
      try {
        context.startService(intent)
      } catch (_: IllegalStateException) {
        // Service is not running or cannot be started in background; nothing to cancel.
      }
    }
  }
}
