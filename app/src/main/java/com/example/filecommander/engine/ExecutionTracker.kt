package com.example.filecommander.engine

import kotlinx.coroutines.flow.MutableStateFlow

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
  ) : ExecutionState()

  data class Finished(
    val total: Int,
    val moved: Int,
    val skipped: Int,
    val failed: Int,
    val durationMs: Long,
    val cancelled: Boolean,
  ) : ExecutionState()

  data class Error(val message: String) : ExecutionState()
}

/** Process-wide state holder publishing the latest [ExecutionState]. */
object ExecutionTracker {
  val state: MutableStateFlow<ExecutionState> = MutableStateFlow(ExecutionState.Idle)
}
