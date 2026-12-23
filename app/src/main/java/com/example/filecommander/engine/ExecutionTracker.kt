package com.example.filecommander.engine

import kotlinx.coroutines.flow.MutableStateFlow

/** Details for a single file that failed during execution. */
data class FailedFileDetail(val path: String, val reason: String)

/** Live execution lifecycle state shared between [FileManagementService] and the Compose UI. */
sealed class ExecutionState {
  data object Idle : ExecutionState()

  data class Running(
    val total: Int,
    val completed: Int,
    val currentFile: String,
    val moved: Int,
    val skipped: Int,
    val failed: Int,
    val ruleName: String,
    val foldersDeleted: Int = 0,
  ) : ExecutionState()

  data class Finished(
    val total: Int,
    val moved: Int,
    val skipped: Int,
    val failed: Int,
    val durationMs: Long,
    val cancelled: Boolean,
    val failedFiles: List<FailedFileDetail> = emptyList(),
    val finishedAtEpochMillis: Long = System.currentTimeMillis(),
    val foldersDeleted: Int = 0,
  ) : ExecutionState()

  data class Error(val message: String) : ExecutionState()
}

/** Process-wide state holder publishing the latest [ExecutionState]. */
object ExecutionTracker {
  const val STALE_FINISHED_THRESHOLD_MS: Long = 10L * 60L * 1000L

  val state: MutableStateFlow<ExecutionState> = MutableStateFlow(ExecutionState.Idle)

  /**
   * Resets [state] back to [ExecutionState.Idle] if the latest state is [ExecutionState.Finished]
   * and older than [maxAgeMillis] (default: 10 minutes).
   */
  fun resetIfStale(
    nowEpochMillis: Long = System.currentTimeMillis(),
    maxAgeMillis: Long = STALE_FINISHED_THRESHOLD_MS,
  ) {
    val current = state.value
    if (
      current is ExecutionState.Finished &&
        nowEpochMillis - current.finishedAtEpochMillis > maxAgeMillis
    ) {
      state.value = ExecutionState.Idle
    }
  }
}
