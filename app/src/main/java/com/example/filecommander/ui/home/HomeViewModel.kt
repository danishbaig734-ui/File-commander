package com.example.filecommander.ui.home

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.filecommander.data.AppPreferences
import com.example.filecommander.data.LastRunSummary
import com.example.filecommander.data.RuleRepository
import com.example.filecommander.data.ServiceLocator
import com.example.filecommander.engine.ExecutionState
import com.example.filecommander.engine.ExecutionTracker
import com.example.filecommander.service.FileManagementService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** UI state rendered by [HomeScreen]. */
data class HomeUiState(
  val executionState: ExecutionState = ExecutionState.Idle,
  val isLoadingRules: Boolean = true,
  val enabledRuleCount: Int = 0,
  val totalRuleCount: Int = 0,
  val lastRunSummary: LastRunSummary? = null,
  val batteryBannerDismissed: Boolean = true,
  val isIgnoringBatteryOptimizations: Boolean = true,
) {
  val showBatteryBanner: Boolean
    get() = !isIgnoringBatteryOptimizations && !batteryBannerDismissed
}

/**
 * ViewModel powering [HomeScreen]: combines live [ExecutionTracker.state], persisted rules count,
 * last-run summary, and battery optimization banner state.
 */
class HomeViewModel(
  ruleRepository: RuleRepository,
  private val appPreferences: AppPreferences,
) : ViewModel() {

  private val refreshedExecutionState = MutableStateFlow(ExecutionTracker.state.value)
  private val isIgnoringBatteryOptimizations = MutableStateFlow(true)
  private val rulesLoaded = MutableStateFlow(false)

  private val trackedRules = ruleRepository.rules.onEach { rulesLoaded.value = true }

  val uiState: StateFlow<HomeUiState> =
    combine(
        ExecutionTracker.state,
        refreshedExecutionState,
        trackedRules,
        appPreferences.lastRunSummary,
        appPreferences.batteryBannerDismissed,
        isIgnoringBatteryOptimizations,
        rulesLoaded,
      ) { values ->
        val liveExecution = values[0] as ExecutionState
        val resumedSnapshot = values[1] as ExecutionState
        @Suppress("UNCHECKED_CAST")
        val rules = values[2] as List<com.example.filecommander.data.Rule>
        val persistedSummary = values[3] as LastRunSummary?
        val bannerDismissed = values[4] as Boolean
        val ignoringBattery = values[5] as Boolean
        val hasLoadedRules = values[6] as Boolean

        val effectiveExecution =
          if (liveExecution is ExecutionState.Idle && resumedSnapshot !is ExecutionState.Idle) {
            resumedSnapshot
          } else {
            liveExecution
          }

        val effectiveSummary =
          persistedSummary
            ?: (effectiveExecution as? ExecutionState.Finished)?.let { finished ->
              LastRunSummary(
                total = finished.total,
                moved = finished.moved,
                skipped = finished.skipped,
                failed = finished.failed,
                durationMs = finished.durationMs,
                cancelled = finished.cancelled,
                finishedAtEpochMillis = finished.finishedAtEpochMillis,
              )
            }

        HomeUiState(
          executionState = effectiveExecution,
          isLoadingRules = !hasLoadedRules,
          enabledRuleCount = rules.count { it.enabled },
          totalRuleCount = rules.size,
          lastRunSummary = effectiveSummary,
          batteryBannerDismissed = bannerDismissed,
          isIgnoringBatteryOptimizations = ignoringBattery,
        )
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(executionState = ExecutionTracker.state.value),
      )

  /**
   * Resets stale [ExecutionState.Finished] entries older than 10 minutes, then re-reads
   * [ExecutionTracker.state] and battery optimization status (called on ON_RESUME).
   */
  fun refreshSystemState(context: Context) {
    ExecutionTracker.resetIfStale()
    refreshedExecutionState.value = ExecutionTracker.state.value
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    isIgnoringBatteryOptimizations.value =
      powerManager.isIgnoringBatteryOptimizations(context.packageName)
  }

  /** Persists dismissal of the battery optimization banner in DataStore. */
  fun dismissBatteryBanner() {
    viewModelScope.launch { appPreferences.setBatteryBannerDismissed(true) }
  }

  /** Starts [FileManagementService] in the foreground. */
  fun startRun(context: Context) {
    FileManagementService.start(context)
  }

  /** Requests cancellation of the active [FileManagementService] run. */
  fun cancelRun(context: Context) {
    FileManagementService.cancel(context)
  }

  /** Opens system battery optimization dialog, falling back to the general list if unavailable. */
  @SuppressLint("BatteryLife")
  fun openBatteryOptimizationSettings(context: Context) {
    val packageIntent =
      Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
        data = "package:${context.packageName}".toUri()
        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    try {
      context.startActivity(packageIntent)
    } catch (_: ActivityNotFoundException) {
      val fallbackIntent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
          if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      runCatching { context.startActivity(fallbackIntent) }
    } catch (_: SecurityException) {
      val fallbackIntent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
          if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      runCatching { context.startActivity(fallbackIntent) }
    }
  }

  companion object {
    val Factory: ViewModelProvider.Factory =
      object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
          return HomeViewModel(
            ruleRepository = ServiceLocator.ruleRepository,
            appPreferences = ServiceLocator.appPreferences,
          ) as T
        }
      }
  }
}
