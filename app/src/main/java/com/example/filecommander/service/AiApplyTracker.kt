package com.example.filecommander.service

import com.example.filecommander.engine.ops.FileOp
import com.example.filecommander.engine.ops.OpSummary
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow

/** Live execution state emitted exclusively by AI Organize apply runs. */
sealed class AiApplyState {
  data object Idle : AiApplyState()

  data class Running(
    val runId: String,
    val total: Int,
    val done: Int,
    val currentFile: String,
    val moved: Int,
    val renamed: Int,
    val trashed: Int,
    val skipped: Int,
    val failed: Int,
    val foldersDeleted: Int,
  ) : AiApplyState()

  data class Finished(
    val runId: String,
    val summary: OpSummary,
  ) : AiApplyState()

  data class Error(val message: String) : AiApplyState()
}

/** Singleton state tracker for AI Organize apply jobs, separate from [ExecutionTracker]. */
object AiApplyTracker {
  val state = MutableStateFlow<AiApplyState>(AiApplyState.Idle)
}

/** In-memory store passing prepared [FileOp] lists from Plan Review to [FileManagementService]. */
object AiPlanHolder {
  private val opsByRunId = ConcurrentHashMap<String, List<FileOp>>()

  fun put(runId: String, ops: List<FileOp>) {
    opsByRunId[runId] = ops
  }

  fun get(runId: String): List<FileOp>? = opsByRunId[runId]

  fun remove(runId: String) {
    opsByRunId.remove(runId)
  }

  internal fun clearForTest() {
    opsByRunId.clear()
  }
}
