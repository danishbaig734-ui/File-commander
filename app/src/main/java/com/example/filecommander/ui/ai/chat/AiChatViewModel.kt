package com.example.filecommander.ui.ai.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.filecommander.ai.AiSettingsRepository
import com.example.filecommander.ai.AiUiPreferences
import com.example.filecommander.ai.FileEntry
import com.example.filecommander.ai.FileScan
import com.example.filecommander.ai.PayloadBuilder
import com.example.filecommander.ai.plan.ActionType
import com.example.filecommander.ai.plan.AiPlan
import com.example.filecommander.ai.plan.AiPlanSession
import com.example.filecommander.ai.plan.AiPlanSessionHolder
import com.example.filecommander.ai.plan.Planner
import com.example.filecommander.data.ServiceLocator
import com.example.filecommander.service.AiApplyState
import com.example.filecommander.service.AiApplyTracker
import java.nio.file.Path
import java.nio.file.Paths
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Message types displayed inside the AI Organize chat timeline. */
sealed class ChatMessage {
  abstract val id: String

  data class User(override val id: String, val text: String) : ChatMessage()

  data class AiProgress(override val id: String, val text: String) : ChatMessage()

  data class AiPlan(
    override val id: String,
    val summary: String,
    val moveCount: Int,
    val renameCount: Int,
    val trashCount: Int,
    val unrecognizedCount: Int,
    val folderCount: Int,
    val root: String,
  ) : ChatMessage()

  data class AiInfo(override val id: String, val text: String) : ChatMessage()

  data class AiError(
    override val id: String,
    val text: String,
    val retryable: Boolean = true,
    val openSettings: Boolean = false,
  ) : ChatMessage()
}

/** One-shot UI events emitted by [AiChatViewModel]. */
sealed class AiChatEvent {
  data object OpenFolderPicker : AiChatEvent()

  data object OpenSettings : AiChatEvent()

  data object OpenReview : AiChatEvent()
}

/** Cached plan snapshot keyed by its [ChatMessage.AiPlan.id] bubble id. */
private data class StoredAiPlan(
  val plan: AiPlan,
  val entries: List<FileEntry>,
  val instruction: String,
  val recursive: Boolean,
)

/**
 * ViewModel backing the AI Organize chat UI wired to the real [FileScan], [PayloadBuilder],
 * [Planner], [AiPlanSessionHolder], and [AiApplyTracker] pipeline.
 */
class AiChatViewModel(
  private val uiPreferences: AiUiPreferences,
  private val settingsRepository: AiSettingsRepository,
  private val planSessionHolder: AiPlanSessionHolder,
  private val generateJson: suspend (
    systemPrompt: String,
    userPrompt: String,
    responseSchemaJson: String,
  ) -> Result<String>,
  private val scanFolder: (
    root: Path,
    recursive: Boolean,
    onProgress: (Int) -> Unit,
  ) -> List<FileEntry> = FileScan::scan,
  private val buildBatches: (
    root: Path,
    entries: List<FileEntry>,
    userInstruction: String,
  ) -> List<PayloadBuilder.Batch> = PayloadBuilder::buildBatches,
  private val applyStateFlow: StateFlow<AiApplyState> = AiApplyTracker.state,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

  val suggestions: List<String> =
    listOf(
      "Sort my documents",
      "Move marksheets to Important/Marksheets",
      "Clean junk file names",
      "Trash old installers and duplicates",
    )

  private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
  val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

  private val _input = MutableStateFlow("")
  val input: StateFlow<String> = _input.asStateFlow()

  private val _isPlanning = MutableStateFlow(false)
  val isPlanning: StateFlow<Boolean> = _isPlanning.asStateFlow()

  private val _selectedFolder = MutableStateFlow<String?>(null)
  val selectedFolder: StateFlow<String?> = _selectedFolder.asStateFlow()

  private val _recursive = MutableStateFlow(false)
  val recursive: StateFlow<Boolean> = _recursive.asStateFlow()

  private val _events = MutableSharedFlow<AiChatEvent>(extraBufferCapacity = 8)
  val events: SharedFlow<AiChatEvent> = _events.asSharedFlow()

  private val plansByBubbleId = mutableMapOf<String, StoredAiPlan>()
  private val promptsByErrorId = mutableMapOf<String, String>()

  private var planningJob: Job? = null
  private var activeApplyBubbleId: String? = null
  private var lastHandledApplyRunId: String? = null
  private var lastHandledApplyError: String? = null

  init {
    viewModelScope.launch {
      uiPreferences.lastFolder.collect { saved -> _selectedFolder.value = saved }
    }
    viewModelScope.launch {
      uiPreferences.recursive.collect { saved -> _recursive.value = saved }
    }
    viewModelScope.launch {
      applyStateFlow.collect { state -> handleApplyState(state) }
    }
  }

  fun onInputChanged(value: String) {
    _input.value = value
  }

  fun onSelectSuggestion(text: String) {
    _input.value = text
  }

  fun onFolderSelected(path: String) {
    _selectedFolder.value = path
    viewModelScope.launch { uiPreferences.setLastFolder(path) }
  }

  fun onRecursiveChanged(enabled: Boolean) {
    _recursive.value = enabled
    viewModelScope.launch { uiPreferences.setRecursive(enabled) }
  }

  /**
   * Validates folder & API key preconditions, appends a [ChatMessage.User] bubble and immediate
   * [ChatMessage.AiProgress] bubble, scans the folder, and runs [Planner.plan] updating the same
   * progress bubble in place.
   */
  fun sendPrompt() {
    val prompt = _input.value.trim()
    if (prompt.isEmpty() || _isPlanning.value || planningJob?.isActive == true) return

    val folderPath = _selectedFolder.value?.trim().orEmpty()
    if (folderPath.isEmpty()) {
      appendMessage(ChatMessage.AiInfo(id = nextId("info"), text = MSG_CHOOSE_FOLDER_FIRST))
      _events.tryEmit(AiChatEvent.OpenFolderPicker)
      return
    }

    val recursiveSnapshot = _recursive.value
    planningJob =
      viewModelScope.launch {
        val apiKey = settingsRepository.apiKey.first()?.trim().orEmpty()
        if (apiKey.isEmpty()) {
          appendMessage(ChatMessage.AiInfo(id = nextId("info"), text = MSG_ADD_API_KEY))
          _events.tryEmit(AiChatEvent.OpenSettings)
          planningJob = null
          return@launch
        }

        runPlanningFlow(
          prompt = prompt,
          folderPath = folderPath,
          recursiveSnapshot = recursiveSnapshot,
          appendUserBubble = true,
        )
      }
  }

  /** Re-runs planning for a retryable [ChatMessage.AiError] without duplicating the user bubble. */
  fun retry(id: String) {
    if (_isPlanning.value || planningJob?.isActive == true) return
    val originalPrompt = promptsByErrorId.remove(id) ?: return

    val folderPath = _selectedFolder.value?.trim().orEmpty()
    if (folderPath.isEmpty()) {
      appendMessage(ChatMessage.AiInfo(id = nextId("info"), text = MSG_CHOOSE_FOLDER_FIRST))
      _events.tryEmit(AiChatEvent.OpenFolderPicker)
      return
    }

    removeMessage(id)
    val recursiveSnapshot = _recursive.value
    planningJob =
      viewModelScope.launch {
        val apiKey = settingsRepository.apiKey.first()?.trim().orEmpty()
        if (apiKey.isEmpty()) {
          appendMessage(ChatMessage.AiInfo(id = nextId("info"), text = MSG_ADD_API_KEY))
          _events.tryEmit(AiChatEvent.OpenSettings)
          planningJob = null
          return@launch
        }

        runPlanningFlow(
          prompt = originalPrompt,
          folderPath = folderPath,
          recursiveSnapshot = recursiveSnapshot,
          appendUserBubble = false,
        )
      }
  }

  /** Passes the stored [AiPlan] + entries to [AiPlanSessionHolder] and opens Plan Review. */
  fun openPlanReview(planBubbleId: String) {
    val stored = plansByBubbleId[planBubbleId]
    if (stored == null) {
      appendMessage(ChatMessage.AiInfo(id = nextId("info"), text = MSG_PLAN_MISSING))
      return
    }
    planSessionHolder.setSession(
      AiPlanSession(
        plan = stored.plan,
        entries = stored.entries,
        userInstruction = stored.instruction,
        recursive = stored.recursive,
      )
    )
    _events.tryEmit(AiChatEvent.OpenReview)
  }

  /** Opens AI Settings from an error bubble action (e.g., invalid API key). */
  fun openSettings() {
    _events.tryEmit(AiChatEvent.OpenSettings)
  }

  fun discardMessage(id: String) {
    plansByBubbleId.remove(id)
    promptsByErrorId.remove(id)
    removeMessage(id)
  }

  override fun onCleared() {
    planningJob?.cancel()
    super.onCleared()
  }

  private suspend fun runPlanningFlow(
    prompt: String,
    folderPath: String,
    recursiveSnapshot: Boolean,
    appendUserBubble: Boolean,
  ) {
    val progressId = nextId("progress")
    if (appendUserBubble) {
      _input.value = ""
      appendMessage(ChatMessage.User(id = nextId("user"), text = prompt))
    }
    _isPlanning.value = true
    appendMessage(ChatMessage.AiProgress(id = progressId, text = MSG_SCANNING))

    val lastBatchError = AtomicReference<String?>(null)
    try {
      val root = Paths.get(folderPath)
      val entries =
        withContext(ioDispatcher) {
          scanFolder(root, recursiveSnapshot) { _ -> }
        }

      if (entries.isEmpty()) {
        replaceMessage(
          targetId = progressId,
          replacement = ChatMessage.AiInfo(id = progressId, text = MSG_NO_FILES_FOUND),
        )
        return
      }

      val batches =
        withContext(ioDispatcher) {
          buildBatches(root, entries, prompt)
        }
      updateProgressText(
        progressId = progressId,
        text = "Planning ${batches.size} AI requests for ${entries.size} files…",
      )

      val wrappedGenerate: suspend (String, String, String) -> Result<String> =
        { systemPrompt, userPrompt, responseSchemaJson ->
          generateJson(systemPrompt, userPrompt, responseSchemaJson).onFailure { error ->
            lastBatchError.set(error.message?.takeIf { it.isNotBlank() } ?: MSG_PLANNING_FAILED)
          }
        }
      val planner = Planner(wrappedGenerate)

      val plan =
        withContext(ioDispatcher) {
          planner.plan(
            root = root,
            entries = entries,
            userInstruction = prompt,
            onBatch = { current, total ->
              updateProgressText(
                progressId = progressId,
                text = "Planning batch $current of $total…",
              )
            },
            isCancelled = { !isActive },
          )
        }

      if (!kotlin.coroutines.coroutineContext.isActive) {
        removeMessage(progressId)
        return
      }

      val allBatchesFailed =
        batches.isNotEmpty() &&
          plan.failedBatches.size >= batches.size &&
          plan.actions.isEmpty() &&
          plan.unrecognized.isEmpty()

      if (allBatchesFailed) {
        val errorText = lastBatchError.get() ?: MSG_PLANNING_FAILED
        removeMessage(progressId)
        appendErrorBubble(errorText = errorText, originalPrompt = prompt)
        return
      }

      removeMessage(progressId)

      if (plan.failedBatches.isNotEmpty()) {
        appendMessage(
          ChatMessage.AiInfo(
            id = nextId("info"),
            text = MSG_PARTIAL_FAILURE_WARNING,
          )
        )
      }

      if (plan.actions.isEmpty() && plan.unrecognized.isEmpty()) {
        appendMessage(
          ChatMessage.AiInfo(
            id = nextId("info"),
            text = MSG_NOTHING_TO_DO,
          )
        )
        return
      }

      val moveCount = plan.actions.count { it.type == ActionType.MOVE }
      val renameCount = plan.actions.count { it.type == ActionType.RENAME }
      val trashCount = plan.actions.count { it.type == ActionType.TRASH }
      val unrecognizedCount = plan.unrecognized.size + plan.unmentioned.size

      val planId = nextId("plan")
      plansByBubbleId[planId] =
        StoredAiPlan(
          plan = plan,
          entries = entries,
          instruction = prompt,
          recursive = recursiveSnapshot,
        )

      appendMessage(
        ChatMessage.AiPlan(
          id = planId,
          summary = plan.summary.ifBlank { MSG_PLAN_READY },
          moveCount = moveCount,
          renameCount = renameCount,
          trashCount = trashCount,
          unrecognizedCount = unrecognizedCount,
          folderCount = plan.folders.size,
          root = folderPath,
        )
      )
    } catch (ce: CancellationException) {
      removeMessage(progressId)
      throw ce
    } catch (e: Exception) {
      removeMessage(progressId)
      val errorText = e.message?.takeIf { it.isNotBlank() } ?: MSG_PLANNING_FAILED
      appendErrorBubble(errorText = errorText, originalPrompt = prompt)
    } finally {
      _isPlanning.value = false
      planningJob = null
    }
  }

  private fun appendErrorBubble(errorText: String, originalPrompt: String) {
    val isInvalidKey = errorText.contains("Invalid API key", ignoreCase = true)
    val errorId = nextId("err")
    val retryable = !isInvalidKey
    if (retryable) {
      promptsByErrorId[errorId] = originalPrompt
    }
    appendMessage(
      ChatMessage.AiError(
        id = errorId,
        text = errorText,
        retryable = retryable,
        openSettings = isInvalidKey,
      )
    )
  }

  private fun handleApplyState(state: AiApplyState) {
    when (state) {
      AiApplyState.Idle -> Unit
      is AiApplyState.Running -> {
        if (state.runId == lastHandledApplyRunId) return
        val existingId = activeApplyBubbleId
        if (existingId == null) {
          val bubbleId = "apply-${state.runId}"
          activeApplyBubbleId = bubbleId
          appendMessage(ChatMessage.AiProgress(id = bubbleId, text = MSG_APPLYING_PLAN))
        }
      }
      is AiApplyState.Finished -> {
        if (state.runId == lastHandledApplyRunId) return
        lastHandledApplyRunId = state.runId
        val s = state.summary
        val text = "Applied: moved ${s.moved}, renamed ${s.renamed}, trashed ${s.trashed}"
        val existingId = activeApplyBubbleId
        activeApplyBubbleId = null
        if (existingId != null) {
          replaceMessage(
            targetId = existingId,
            replacement = ChatMessage.AiInfo(id = existingId, text = text),
          )
        } else {
          appendMessage(ChatMessage.AiInfo(id = nextId("apply-done"), text = text))
        }
      }
      is AiApplyState.Error -> {
        val existingId = activeApplyBubbleId
        activeApplyBubbleId = null
        if (existingId != null) {
          removeMessage(existingId)
        }
        if (state.message != lastHandledApplyError) {
          lastHandledApplyError = state.message
          appendMessage(
            ChatMessage.AiError(
              id = nextId("apply-err"),
              text = state.message,
              retryable = false,
            )
          )
        }
      }
    }
  }

  private fun appendMessage(message: ChatMessage) {
    _messages.update { it + message }
  }

  private fun removeMessage(id: String) {
    _messages.update { list -> list.filterNot { it.id == id } }
  }

  private fun replaceMessage(targetId: String, replacement: ChatMessage) {
    _messages.update { list ->
      val index = list.indexOfFirst { it.id == targetId }
      if (index == -1) {
        list + replacement
      } else {
        list.toMutableList().apply { set(index, replacement) }
      }
    }
  }

  private fun updateProgressText(progressId: String, text: String) {
    _messages.update { list ->
      val index = list.indexOfFirst { it.id == progressId }
      if (index == -1) {
        list
      } else {
        val current = list[index]
        if (current is ChatMessage.AiProgress && current.text != text) {
          list.toMutableList().apply { set(index, current.copy(text = text)) }
        } else {
          list
        }
      }
    }
  }

  private fun nextId(prefix: String): String = "$prefix-${UUID.randomUUID()}"

  companion object {
    const val MSG_CHOOSE_FOLDER_FIRST = "Choose a folder first"
    const val MSG_ADD_API_KEY = "Add your API key in settings"
    const val MSG_SCANNING = "Scanning folder…"
    const val MSG_NO_FILES_FOUND = "No files found in this folder"
    const val MSG_PARTIAL_FAILURE_WARNING =
      "Some batches failed — you can retry inside review"
    const val MSG_NOTHING_TO_DO = "AI found nothing to do with these files"
    const val MSG_PLAN_READY = "Plan ready"
    const val MSG_PLANNING_FAILED = "Planning failed — please try again"
    const val MSG_APPLYING_PLAN = "Applying plan…"
    const val MSG_PLAN_MISSING = "Plan is no longer available. Please run again."

    val Factory: ViewModelProvider.Factory =
      object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
          return AiChatViewModel(
            uiPreferences = ServiceLocator.aiUiPreferences,
            settingsRepository = ServiceLocator.aiSettingsRepository,
            planSessionHolder = ServiceLocator.aiPlanSessionHolder,
            generateJson = ServiceLocator.geminiClient::generateJson,
          ) as T
        }
      }
  }
}
