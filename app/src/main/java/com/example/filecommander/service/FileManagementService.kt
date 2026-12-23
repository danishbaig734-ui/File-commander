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
import com.example.filecommander.engine.ops.MoveOp
import com.example.filecommander.engine.ops.OpExecutor
import com.example.filecommander.engine.ops.OpSummary
import com.example.filecommander.engine.ops.RenameOp
import com.example.filecommander.engine.ops.TrashOp
import com.example.filecommander.ui.common.FolderGuard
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
  private val aiCancelRequested = AtomicBoolean(false)

  @Volatile private var executionJob: Job? = null
  @Volatile private var aiJob: Job? = null
  @Volatile private var activeAiRunId: String? = null
  private var wakeLock: PowerManager.WakeLock? = null
  private var aiWakeLock: PowerManager.WakeLock? = null

  override fun onCreate() {
    super.onCreate()
    ServiceLocator.init(applicationContext)
    createNotificationChannels()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_CANCEL -> {
        cancelRequested.set(true)
        if (executionJob?.isActive != true && aiJob?.isActive != true) {
          stopSelf()
        }
        return START_NOT_STICKY
      }

      ACTION_CANCEL_AI -> {
        val targetRunId = intent.getStringExtra(EXTRA_RUN_ID)
        if (targetRunId.isNullOrBlank() || targetRunId == activeAiRunId) {
          aiCancelRequested.set(true)
        }
        if (aiJob?.isActive != true && executionJob?.isActive != true) {
          stopSelf()
        }
        return START_NOT_STICKY
      }

      ACTION_AI_APPLY -> {
        val runId = intent.getStringExtra(EXTRA_RUN_ID).orEmpty()
        handleAiApply(runId, startId)
        return START_NOT_STICKY
      }
    }

    // Ignore duplicate start commands while a main run is already active.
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
          if (aiJob?.isActive != true) {
            ServiceCompat.stopForeground(
              this@FileManagementService,
              ServiceCompat.STOP_FOREGROUND_REMOVE,
            )
            stopSelf(startId)
          }
        }
      }

    return START_NOT_STICKY
  }

  private fun handleAiApply(runId: String, startId: Int) {
    if (aiJob?.isActive == true) {
      return
    }
    val ops = AiPlanHolder.get(runId)
    if (runId.isBlank() || ops.isNullOrEmpty()) {
      AiApplyTracker.state.value = AiApplyState.Error("No AI actions found to apply.")
      if (executionJob?.isActive != true) {
        stopSelf(startId)
      }
      return
    }

    FolderGuard.registerStorageRoots(this)
    val forbiddenReason =
      ops.firstNotNullOfOrNull { op ->
        when (op) {
          is MoveOp ->
            FolderGuard.check(op.source).takeUnless { it.allowed }?.reason
              ?: FolderGuard.check(op.destDir).takeUnless { it.allowed }?.reason
          is RenameOp -> FolderGuard.check(op.source).takeUnless { it.allowed }?.reason
          is TrashOp ->
            FolderGuard.check(op.root).takeUnless { it.allowed }?.reason
              ?: FolderGuard.check(op.source).takeUnless { it.allowed }?.reason
        }
      }
    if (forbiddenReason != null) {
      AiPlanHolder.remove(runId)
      AiApplyTracker.state.value = AiApplyState.Error(forbiddenReason)
      if (executionJob?.isActive != true) {
        stopSelf(startId)
      }
      return
    }

    aiCancelRequested.set(false)
    activeAiRunId = runId

    val initialState =
      AiApplyState.Running(
        runId = runId,
        total = ops.size,
        done = 0,
        currentFile = getString(R.string.notification_ai_apply_moving),
        moved = 0,
        renamed = 0,
        trashed = 0,
        skipped = 0,
        failed = 0,
        foldersDeleted = 0,
      )

    val foregroundServiceType =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
      } else {
        0
      }

    if (executionJob?.isActive != true) {
      ServiceCompat.startForeground(
        this,
        AI_PROGRESS_NOTIFICATION_ID,
        buildAiProgressNotification(initialState),
        foregroundServiceType,
      )
    } else {
      notifySafely(AI_PROGRESS_NOTIFICATION_ID, buildAiProgressNotification(initialState))
    }

    AiApplyTracker.state.value = initialState
    acquireAiWakeLock()

    aiJob =
      serviceScope.launch {
        try {
          val summary =
            OpExecutor.execute(
              ops = ops,
              onProgress = { progress ->
                if (
                  progress.done == 1 ||
                    progress.done == progress.total ||
                    progress.done % AI_PROGRESS_THROTTLE == 0
                ) {
                  val runningState =
                    AiApplyState.Running(
                      runId = runId,
                      total = progress.total,
                      done = progress.done,
                      currentFile = progress.currentFile,
                      moved = progress.moved,
                      renamed = progress.renamed,
                      trashed = progress.trashed,
                      skipped = progress.skipped,
                      failed = progress.failed,
                      foldersDeleted = progress.foldersDeleted,
                    )
                  AiApplyTracker.state.value = runningState
                  notifySafely(
                    AI_PROGRESS_NOTIFICATION_ID,
                    buildAiProgressNotification(runningState),
                  )
                }
              },
              isCancelled = { aiCancelRequested.get() },
            )
          AiApplyTracker.state.value = AiApplyState.Finished(runId = runId, summary = summary)
          notifySafely(AI_RESULT_NOTIFICATION_ID, buildAiCompletionNotification(summary))
        } catch (ce: CancellationException) {
          val current = AiApplyTracker.state.value
          if (current is AiApplyState.Running) {
            AiApplyTracker.state.value =
              AiApplyState.Finished(
                runId = runId,
                summary =
                  OpSummary(
                    total = current.total,
                    moved = current.moved,
                    renamed = current.renamed,
                    trashed = current.trashed,
                    skipped = current.skipped,
                    failed = current.failed,
                    foldersDeleted = current.foldersDeleted,
                    cancelled = true,
                    durationMs = 0L,
                    failures = emptyList(),
                  ),
              )
          }
          throw ce
        } catch (t: Throwable) {
          val message =
            t.message?.takeIf { it.isNotBlank() } ?: getString(R.string.engine_error_default)
          AiApplyTracker.state.value = AiApplyState.Error(message)
          notifySafely(AI_RESULT_NOTIFICATION_ID, buildErrorNotification(message))
        } finally {
          releaseAiWakeLock()
          AiPlanHolder.remove(runId)
          activeAiRunId = null
          aiJob = null
          NotificationManagerCompat.from(this@FileManagementService).cancel(AI_PROGRESS_NOTIFICATION_ID)
          if (executionJob?.isActive != true) {
            ServiceCompat.stopForeground(
              this@FileManagementService,
              ServiceCompat.STOP_FOREGROUND_REMOVE,
            )
            stopSelf(startId)
          }
        }
      }
  }

  override fun onDestroy() {
    cancelRequested.set(true)
    aiCancelRequested.set(true)
    serviceScope.cancel()
    releaseWakeLock()
    releaseAiWakeLock()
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

  private fun acquireAiWakeLock() {
    val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
    val lock =
      aiWakeLock
        ?: powerManager
          .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, AI_WAKE_LOCK_TAG)
          .apply { setReferenceCounted(false) }
          .also { aiWakeLock = it }

    if (!lock.isHeld) {
      lock.acquire(WAKE_LOCK_TIMEOUT_MS)
    }
  }

  private fun releaseAiWakeLock() {
    val lock = aiWakeLock ?: return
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

    val aiApplyChannel =
      NotificationChannel(
        CHANNEL_AI_APPLY,
        getString(R.string.notification_channel_ai_apply_name),
        NotificationManager.IMPORTANCE_LOW,
      ).apply {
        description = getString(R.string.notification_channel_ai_apply_desc)
        setShowBadge(false)
      }

    val resultsChannel =
      NotificationChannel(
        CHANNEL_RESULTS,
        getString(R.string.notification_channel_results_name),
        NotificationManager.IMPORTANCE_DEFAULT,
      ).apply { description = getString(R.string.notification_channel_results_desc) }

    notificationManager.createNotificationChannel(progressChannel)
    notificationManager.createNotificationChannel(aiApplyChannel)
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

  private fun buildAiProgressNotification(state: AiApplyState.Running): Notification {
    val contentText =
      if (state.done == 0 || state.currentFile.isBlank()) {
        getString(R.string.notification_ai_apply_moving)
      } else {
        formatTruncatedText(state.currentFile)
      }
    return NotificationCompat.Builder(this, CHANNEL_AI_APPLY)
      .setSmallIcon(R.drawable.ic_stat_file_commander)
      .setContentTitle(getString(R.string.notification_ai_apply_title))
      .setContentText(contentText)
      .setSubText(if (state.total > 0) "${state.done}/${state.total}" else null)
      .setProgress(state.total.coerceAtLeast(0), state.done.coerceAtLeast(0), state.total == 0)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setCategory(NotificationCompat.CATEGORY_PROGRESS)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setContentIntent(createMainActivityPendingIntent())
      .addAction(
        0,
        getString(R.string.notification_action_cancel),
        createCancelAiPendingIntent(state.runId),
      )
      .build()
  }

  private fun buildAiCompletionNotification(summary: OpSummary): Notification {
    val title =
      if (summary.cancelled) {
        getString(R.string.notification_ai_apply_cancelled_title)
      } else {
        getString(R.string.notification_ai_apply_complete_title)
      }
    val text =
      getString(
        R.string.notification_ai_apply_summary,
        summary.moved,
        summary.renamed,
        summary.trashed,
        summary.failed,
      )
    return NotificationCompat.Builder(this, CHANNEL_RESULTS)
      .setSmallIcon(R.drawable.ic_stat_file_commander)
      .setContentTitle(title)
      .setContentText(text)
      .setAutoCancel(true)
      .setPriority(NotificationCompat.PRIORITY_DEFAULT)
      .setContentIntent(createMainActivityPendingIntent())
      .build()
  }

  private fun createCancelAiPendingIntent(runId: String): PendingIntent {
    val cancelIntent =
      Intent(this, FileManagementService::class.java).apply {
        action = ACTION_CANCEL_AI
        putExtra(EXTRA_RUN_ID, runId)
      }
    return PendingIntent.getService(
      this,
      REQUEST_CANCEL_AI,
      cancelIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
  }

  companion object {
    const val CHANNEL_PROGRESS = "file_commander_progress"
    const val CHANNEL_AI_APPLY = "ai_apply"
    const val CHANNEL_RESULTS = "results"

    const val ACTION_START = "com.example.filecommander.action.START_EXECUTION"
    const val ACTION_CANCEL = "com.example.filecommander.action.CANCEL_EXECUTION"
    const val ACTION_AI_APPLY = "com.example.filecommander.action.AI_APPLY"
    const val ACTION_CANCEL_AI = "com.example.filecommander.action.CANCEL_AI"
    const val EXTRA_RUN_ID = "extra_run_id"

    private const val PROGRESS_NOTIFICATION_ID = 1001
    private const val RESULT_NOTIFICATION_ID = 1002
    private const val AI_PROGRESS_NOTIFICATION_ID = 1003
    private const val AI_RESULT_NOTIFICATION_ID = 1004
    private const val REQUEST_OPEN_APP = 2001
    private const val REQUEST_CANCEL = 2002
    private const val REQUEST_CANCEL_AI = 2003

    private const val WAKE_LOCK_TAG = "filecommander:run"
    private const val AI_WAKE_LOCK_TAG = "filecommander:ai_apply"
    private const val WAKE_LOCK_TIMEOUT_MS = 30L * 60L * 1000L
    private const val MAX_CAPTURED_FAILURES = 100
    private const val AI_PROGRESS_THROTTLE = 25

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

    /** Starts [FileManagementService] in the foreground to apply queued AI ops for [runId]. */
    fun startAiApply(context: Context, runId: String) {
      val intent =
        Intent(context, FileManagementService::class.java).apply {
          action = ACTION_AI_APPLY
          putExtra(EXTRA_RUN_ID, runId)
        }
      ContextCompat.startForegroundService(context, intent)
    }

    /** Signals an active AI apply run to stop cleanly and still flush its trash manifest. */
    fun cancelAiApply(context: Context, runId: String) {
      val intent =
        Intent(context, FileManagementService::class.java).apply {
          action = ACTION_CANCEL_AI
          putExtra(EXTRA_RUN_ID, runId)
        }
      try {
        context.startService(intent)
      } catch (_: IllegalStateException) {
        // Service is not running or cannot be started in background.
      }
    }
  }
}
