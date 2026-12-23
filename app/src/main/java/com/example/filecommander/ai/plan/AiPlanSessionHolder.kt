package com.example.filecommander.ai.plan

import com.example.filecommander.ai.FileEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Snapshot passed from the AI Organize screen to the Plan Review screen in memory. */
data class AiPlanSession(
  val plan: AiPlan,
  val entries: List<FileEntry>,
  val userInstruction: String,
  val recursive: Boolean,
)

/** In-memory holder avoiding Parcelable/Bundle serialization of `java.nio.file.Path`. */
class AiPlanSessionHolder {
  private val _current = MutableStateFlow<AiPlanSession?>(null)
  val current: StateFlow<AiPlanSession?> = _current.asStateFlow()

  fun setSession(session: AiPlanSession) {
    _current.value = session
  }

  fun clear() {
    _current.value = null
  }
}
