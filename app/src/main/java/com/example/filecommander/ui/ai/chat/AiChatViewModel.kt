package com.example.filecommander.ui.ai.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.filecommander.ai.AiMode
import com.example.filecommander.ai.AiSettingsRepository
import com.example.filecommander.ai.AiUiPreferences
import com.example.filecommander.ai.ChatRole
import com.example.filecommander.ai.ChatTurn
import com.example.filecommander.ai.FileEntry
import com.example.filecommander.ai.FileScan
import com.example.filecommander.ai.PayloadBuilder
import com.example.filecommander.ai.chat.ChatContext
import com.example.filecommander.ai.chat.ChatContextBuilder
import com.example.filecommander.ai.chat.ChatPayload
import com.example.filecommander.ai.plan.ActionType
import com.example.filecommander.ai.plan.AiPlan
import com.example.filecommander.ai.plan.AiPlanSession
import com.example.filecommander.ai.plan.AiPlanSessionHolder
import com.example.filecommander.ai.plan.Planner
import com.example.filecommander.ai.trash.TrashManager
import com.example.filecommander.ai.trash.TrashSummary
import com.example.filecommander.data.Rule
import com.example.filecommander.data.ServiceLocator
import com.example.filecommander.service.AiApplyState
import com.example.filecommander.service.AiApplyTracker
import com.example.filecommander.ui.common.FolderGuard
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

/** Lifecycle state of an [ChatMessage.AiPlan] bubble preventing duplicate applies. */
enum class PlanBubbleStatus {
  PENDING,
  APPLYING,
  APPLIED,
}

/** Message types displayed inside the AI Organize chat timeline. */
sealed class ChatMessage {
  abstract val id: String
  abstract val mode: AiMode

  data class User(
    override val id: String,
    val text: String,
    override val mode: AiMode = AiMode.PLAN,
  ) : ChatMessage()

  data class AiProgress(
    override val id: String,
    val text: String,
    override val mode: AiMode = AiMode.PLAN,
  ) : ChatMessage()

  data class AiPlan(
    override val id: String,
    val summary: String,
    val moveCount: Int,
    val renameCount: Int,
    val trashCount: Int,
    val unrecognizedCount: Int,
    val folderCount: Int,
    val root: String,
    val status: PlanBubbleStatus = PlanBubbleStatus.PENDING,
    val appliedSummary: String? = null,
    val rulesApplied: List<String> = emptyList(),
    val folderCaptions: Map<String, String> = emptyMap(),
    override val mode: AiMode = AiMode.PLAN,
  ) : ChatMessage()

  data class AiText(
    override val id: String,
    val text: String,
    val planSuggestion: String? = null,
    override val mode: AiMode = AiMode.CHAT,
  ) : ChatMessage()

  data class AiInfo(
    override val id: String,
    val text: String,
    override val mode: AiMode = AiMode.PLAN,
  ) : ChatMessage()

  data class AiError(
    override val id: String,
    val text: String,
    val retryable: Boolean = true,
    val openSettings: Boolean = false,
    override val mode: AiMode = AiMode.PLAN,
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
  ) -> List<PayloadBuilder.Batch> = { r, e, i -> PayloadBuilder.buildBatches(r, e, i) },
  private val applyStateFlow: StateFlow<AiApplyState> = AiApplyTracker.state,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val loadTrashSummary: suspend () -> TrashSummary = TrashManager::loadSummary,
  private val loadRules: suspend () -> List<Rule> = { emptyList() },
  private val buildChatContext: suspend (
    root: Path,
    recursive: Boolean,
    onProgress: (String) -> Unit,
  ) -> ChatContext = ChatContextBuilder::build,
  private val chatWithContext: suspend (
    history: List<ChatTurn>,
    contextJson: String,
    userMessage: String,
  ) -> Result<String> = { _, _, _ -> Result.failure(IllegalStateException("Chat is not configured")) },
) : ViewModel() {

  private val _mode = MutableStateFlow(AiMode.PLAN)
  val mode: StateFlow<AiMode> = _mode.asStateFlow()

  private val _messagesPlan = MutableStateFlow<List<ChatMessage>>(emptyList())
  val messagesPlan: StateFlow<List<ChatMessage>> = _messagesPlan.asStateFlow()

  private val _messagesChat = MutableStateFlow<List<ChatMessage>>(emptyList())
  val messagesChat: StateFlow<List<ChatMessage>> = _messagesChat.asStateFlow()

  private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
  val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

  private val _chatHistory = MutableStateFlow<List<ChatTurn>>(emptyList())
  val chatHistory: StateFlow<List<ChatTurn>> = _chatHistory.asStateFlow()

  private val _chatContext = MutableStateFlow<ChatContext?>(null)
  val chatContext: StateFlow<ChatContext?> = _chatContext.asStateFlow()

  private val _isChatResponding = MutableStateFlow(false)
  val isChatResponding: StateFlow<Boolean> = _isChatResponding.asStateFlow()

  private val _chatError = MutableStateFlow<String?>(null)
  val chatError: StateFlow<String?> = _chatError.asStateFlow()

  private val _input = MutableStateFlow("")
  val input: StateFlow<String> = _input.asStateFlow()

  private val _isPlanning = MutableStateFlow(false)
  val isPlanning: StateFlow<Boolean> = _isPlanning.asStateFlow()

  private val _isApplying = MutableStateFlow(false)
  val isApplying: StateFlow<Boolean> = _isApplying.asStateFlow()

  private val _selectedFolder = MutableStateFlow<String?>(null)
  val selectedFolder: StateFlow<String?> = _selectedFolder.asStateFlow()

  private val _recursive = MutableStateFlow(false)
  val recursive: StateFlow<Boolean> = _recursive.asStateFlow()

  private val _trashSummary = MutableStateFlow(TrashSummary(fileCount = 0, totalSizeBytes = 0L))
  val trashSummary: StateFlow<TrashSummary> = _trashSummary.asStateFlow()

  private val _events = MutableSharedFlow<AiChatEvent>(extraBufferCapacity = 8)
  val events: SharedFlow<AiChatEvent> = _events.asSharedFlow()

  private val plansByBubbleId = mutableMapOf<String, StoredAiPlan>()
  private val promptsByErrorId = mutableMapOf<String, String>()
  private val chatPromptsByErrorId = mutableMapOf<String, String>()

  private var planningJob: Job? = null
  private var chatJob: Job? = null
  private var activePlanBubbleId: String? = null
  private var activeApplyRunId: String? = null
  private var reviewApplyConfirmed: Boolean = false
  private var lastHandledApplyRunId: String? =
    (applyStateFlow.value as? AiApplyState.Finished)?.runId
  private var lastHandledApplyError: String? =
    (applyStateFlow.value as? AiApplyState.Error)?.message

  init {
    viewModelScope.launch {
      uiPreferences.lastFolder.collect { saved ->
        _selectedFolder.value = saved?.trim()?.takeIf { it.isNotEmpty() }
      }
    }
    viewModelScope.launch {
      uiPreferences.recursive.collect { saved -> _recursive.value = saved }
    }
    viewModelScope.launch {
      applyStateFlow.collect { state -> handleApplyState(state) }
    }
    refreshTrashSummary()
  }

  fun refreshTrashSummary() {
    viewModelScope.launch {
      val summary =
        try {
          loadTrashSummary()
        } catch (_: Exception) {
          TrashSummary(fileCount = 0, totalSizeBytes = 0L)
        }
      _trashSummary.value = summary
    }
  }

  fun setMode(newMode: AiMode) {
    if (_mode.value == newMode) return
    val previous = _mode.value
    if (previous == AiMode.PLAN && (_isPlanning.value || planningJob?.isActive == true)) {
      planningJob?.cancel()
      planningJob = null
      _isPlanning.value = false
      appendMessage(
        ChatMessage.AiInfo(
          id = nextId("info"),
          text = MSG_PLAN_CANCELLED_SWITCH,
          mode = AiMode.PLAN,
        )
      )
    } else if (previous == AiMode.CHAT && (_isChatResponding.value || chatJob?.isActive == true)) {
      chatJob?.cancel()
      chatJob = null
      _isChatResponding.value = false
      appendMessage(
        ChatMessage.AiInfo(
          id = nextId("chat-info"),
          text = MSG_CHAT_CANCELLED_SWITCH,
          mode = AiMode.CHAT,
        )
      )
    }
    _mode.value = newMode
    syncVisibleMessages()
  }

  /** Switches from Chat mode to Plan mode with [instruction] prefilled — never auto-sends. */
  fun handoffToPlan(instruction: String) {
    val clean = instruction.trim()
    if (clean.isEmpty()) return
    setMode(AiMode.PLAN)
    _input.value = clean
    appendMessage(
      ChatMessage.AiInfo(
        id = nextId("info"),
        text = MSG_SWITCHED_FROM_CHAT,
        mode = AiMode.PLAN,
      )
    )
  }

  /** Clears read-only chat history and cached context for the current or selected folder. */
  fun resetChatContext(folderPath: String? = _selectedFolder.value) {
    chatJob?.cancel()
    chatJob = null
    _isChatResponding.value = false
    _chatHistory.value = emptyList()
    _chatContext.value = null
    _chatError.value = null
    chatPromptsByErrorId.clear()
    val label =
      folderPath?.trim()?.takeIf { it.isNotEmpty() }?.let { path ->
        runCatching { Paths.get(path).fileName?.toString() }.getOrNull()?.takeIf { it.isNotBlank() }
          ?: path
      } ?: "folder"
    appendMessage(
      ChatMessage.AiInfo(
        id = nextId("chat-info"),
        text = "Context reset for $label",
        mode = AiMode.CHAT,
      )
    )
  }

  fun onInputChanged(value: String) {
    _input.value = value
  }

  fun onFolderSelected(path: String) {
    val check = FolderGuard.check(path)
    if (!check.allowed) {
      appendMessage(
        ChatMessage.AiInfo(
          id = nextId("info"),
          text = check.reason ?: FolderGuard.REASON_ROOT,
          mode = _mode.value,
        )
      )
      return
    }
    val previous = _selectedFolder.value
    _selectedFolder.value = path
    viewModelScope.launch { uiPreferences.setLastFolder(path) }
    if (previous != path &&
      (previous != null ||
        _chatHistory.value.isNotEmpty() ||
        _chatContext.value != null ||
        _messagesChat.value.isNotEmpty())
    ) {
      resetChatContext(path)
    }
  }

  fun onRecursiveChanged(enabled: Boolean) {
    _recursive.value = enabled
    viewModelScope.launch { uiPreferences.setRecursive(enabled) }
  }

  /**
   * Sends a read-only question in Chat mode without modifying files or blocking Plan mode.
   */
  fun sendChatPrompt() {
    val prompt = _input.value.trim()
    if (prompt.isEmpty() || _isChatResponding.value || chatJob?.isActive == true) return

    val folderPath = _selectedFolder.value?.trim().orEmpty()
    if (folderPath.isEmpty()) {
      appendMessage(
        ChatMessage.AiInfo(
          id = nextId("chat-info"),
          text = MSG_CHOOSE_FOLDER_FIRST,
          mode = AiMode.CHAT,
        )
      )
      _events.tryEmit(AiChatEvent.OpenFolderPicker)
      return
    }
    if (!FolderGuard.check(folderPath).allowed) {
      _selectedFolder.value = null
      viewModelScope.launch { uiPreferences.setLastFolder("") }
      appendMessage(
        ChatMessage.AiInfo(
          id = nextId("chat-info"),
          text = MSG_CHOOSE_VALID_SUBFOLDER,
          mode = AiMode.CHAT,
        )
      )
      _events.tryEmit(AiChatEvent.OpenFolderPicker)
      return
    }

    chatJob =
      viewModelScope.launch {
        val apiKey = settingsRepository.apiKey.first()?.trim().orEmpty()
        if (apiKey.isEmpty()) {
          appendMessage(
            ChatMessage.AiInfo(
              id = nextId("chat-info"),
              text = MSG_ADD_API_KEY,
              mode = AiMode.CHAT,
            )
          )
          _events.tryEmit(AiChatEvent.OpenSettings)
          chatJob = null
          return@launch
        }

        runChatFlow(prompt = prompt, folderPath = folderPath, appendUserBubble = true)
      }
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
    if (!FolderGuard.check(folderPath).allowed) {
      _selectedFolder.value = null
      viewModelScope.launch { uiPreferences.setLastFolder("") }
      appendMessage(ChatMessage.AiInfo(id = nextId("info"), text = MSG_CHOOSE_VALID_SUBFOLDER))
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

  /** Re-runs planning or chat for a retryable [ChatMessage.AiError] without duplicating the user bubble. */
  fun retry(id: String) {
    val chatPrompt = chatPromptsByErrorId.remove(id)
    if (chatPrompt != null) {
      if (_isChatResponding.value || chatJob?.isActive == true) return
      val folderPath = _selectedFolder.value?.trim().orEmpty()
      if (folderPath.isEmpty()) {
        appendMessage(
          ChatMessage.AiInfo(id = nextId("chat-info"), text = MSG_CHOOSE_FOLDER_FIRST, mode = AiMode.CHAT)
        )
        _events.tryEmit(AiChatEvent.OpenFolderPicker)
        return
      }
      removeMessage(id)
      chatJob =
        viewModelScope.launch {
          val apiKey = settingsRepository.apiKey.first()?.trim().orEmpty()
          if (apiKey.isEmpty()) {
            appendMessage(
              ChatMessage.AiInfo(id = nextId("chat-info"), text = MSG_ADD_API_KEY, mode = AiMode.CHAT)
            )
            _events.tryEmit(AiChatEvent.OpenSettings)
            chatJob = null
            return@launch
          }
          runChatFlow(prompt = chatPrompt, folderPath = folderPath, appendUserBubble = false)
        }
      return
    }

    if (_isPlanning.value || planningJob?.isActive == true) return
    val originalPrompt = promptsByErrorId.remove(id) ?: return

    val folderPath = _selectedFolder.value?.trim().orEmpty()
    if (folderPath.isEmpty()) {
      appendMessage(ChatMessage.AiInfo(id = nextId("info"), text = MSG_CHOOSE_FOLDER_FIRST))
      _events.tryEmit(AiChatEvent.OpenFolderPicker)
      return
    }
    if (!FolderGuard.check(folderPath).allowed) {
      _selectedFolder.value = null
      viewModelScope.launch { uiPreferences.setLastFolder("") }
      appendMessage(ChatMessage.AiInfo(id = nextId("info"), text = MSG_CHOOSE_VALID_SUBFOLDER))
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

  /**
   * Transitions a [PlanBubbleStatus.PENDING] plan bubble to [PlanBubbleStatus.APPLYING] immediately
   * to guard against double-taps, stores the session in [AiPlanSessionHolder], and opens Review.
   */
  fun openPlanReview(planBubbleId: String) {
    if (_isPlanning.value || _isApplying.value || activePlanBubbleId != null) return

    val bubble =
      _messagesPlan.value.firstOrNull { it.id == planBubbleId } as? ChatMessage.AiPlan ?: return
    if (bubble.status != PlanBubbleStatus.PENDING) return

    val stored = plansByBubbleId[planBubbleId]
    if (stored == null) {
      appendMessage(ChatMessage.AiInfo(id = nextId("info"), text = MSG_PLAN_MISSING))
      return
    }

    // Snapshot any pre-existing terminal apply state so it cannot falsely resolve this new review.
    when (val current = applyStateFlow.value) {
      is AiApplyState.Finished -> lastHandledApplyRunId = current.runId
      is AiApplyState.Error -> lastHandledApplyError = current.message
      else -> Unit
    }

    activePlanBubbleId = planBubbleId
    activeApplyRunId = null
    reviewApplyConfirmed = false
    _isApplying.value = true
    updatePlanBubble(planBubbleId) {
      it.copy(status = PlanBubbleStatus.APPLYING, appliedSummary = null)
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

  /** Marks that the user confirmed Apply inside PlanReviewScreen. */
  fun markApplyConfirmed() {
    if (activePlanBubbleId != null) {
      reviewApplyConfirmed = true
    }
  }

  /**
   * Reverts an active plan bubble back to [PlanBubbleStatus.PENDING] when the user backs out of
   * PlanReviewScreen without starting an apply run.
   */
  fun onReviewDismissedWithoutApply() {
    val targetId = activePlanBubbleId ?: return
    if (
      reviewApplyConfirmed ||
        activeApplyRunId != null ||
        applyStateFlow.value is AiApplyState.Running
    ) {
      return
    }
    activePlanBubbleId = null
    _isApplying.value = false
    updatePlanBubble(targetId) { it.copy(status = PlanBubbleStatus.PENDING) }
  }

  /** Opens AI Settings from an error bubble action (e.g., invalid API key). */
  fun openSettings() {
    _events.tryEmit(AiChatEvent.OpenSettings)
  }

  fun discardMessage(id: String) {
    if (id == activePlanBubbleId) return
    plansByBubbleId.remove(id)
    promptsByErrorId.remove(id)
    chatPromptsByErrorId.remove(id)
    removeMessage(id)
  }

  override fun onCleared() {
    planningJob?.cancel()
    chatJob?.cancel()
    super.onCleared()
  }

  private suspend fun runChatFlow(
    prompt: String,
    folderPath: String,
    appendUserBubble: Boolean,
  ) {
    val recursiveSnapshot = _recursive.value
    val root = Paths.get(folderPath).toAbsolutePath().normalize()
    val infoId = nextId("chat-ctx")
    val progressId = nextId("chat-progress")

    if (appendUserBubble) {
      _input.value = ""
      appendMessage(ChatMessage.User(id = nextId("chat-user"), text = prompt, mode = AiMode.CHAT))
    }
    _isChatResponding.value = true
    _chatError.value = null

    var addedContextInfo = false
    var addedProgress = false
    try {
      val existingContext = _chatContext.value
      val needsScan =
        existingContext == null ||
          existingContext.root.toAbsolutePath().normalize() != root ||
          existingContext.recursive != recursiveSnapshot

      val context =
        if (needsScan) {
          addedContextInfo = true
          appendMessage(
            ChatMessage.AiInfo(id = infoId, text = MSG_CHAT_READING_FOLDER, mode = AiMode.CHAT)
          )
          val built =
            withContext(ioDispatcher) {
              buildChatContext(root, recursiveSnapshot) { status ->
                updateChatInfoText(infoId, status)
              }
            }
          _chatContext.value = built
          replaceMessage(
            targetId = infoId,
            replacement =
              ChatMessage.AiInfo(
                id = infoId,
                text = "Ready — ${built.totalFiles} files. Ask anything.",
                mode = AiMode.CHAT,
              ),
          )
          built
        } else {
          existingContext
        }

      addedProgress = true
      appendMessage(
        ChatMessage.AiProgress(id = progressId, text = MSG_CHAT_THINKING, mode = AiMode.CHAT)
      )

      val historySnapshot = _chatHistory.value
      val contextJson = ChatPayload.build(context)
      val result =
        withContext(ioDispatcher) {
          chatWithContext(historySnapshot, contextJson, prompt)
        }
      result
        .onSuccess { reply ->
          val cleanReply = reply.trim().ifEmpty { "No response received." }
          _chatHistory.update { current ->
            (current + ChatTurn(ChatRole.USER, prompt) + ChatTurn(ChatRole.MODEL, cleanReply))
              .takeLast(MAX_CHAT_HISTORY_TURNS)
          }
          val suggestion = prompt.takeIf(::hasPlanIntent)
          replaceMessage(
            targetId = progressId,
            replacement =
              ChatMessage.AiText(
                id = progressId,
                text = cleanReply,
                planSuggestion = suggestion,
                mode = AiMode.CHAT,
              ),
          )
        }
        .onFailure { error ->
          val errorText = error.message?.takeIf { it.isNotBlank() } ?: MSG_PLANNING_FAILED
          val isInvalidKey = errorText.contains("Invalid API key", ignoreCase = true)
          val retryable = !isInvalidKey
          _chatError.value = errorText
          if (retryable) {
            chatPromptsByErrorId[progressId] = prompt
          }
          replaceMessage(
            targetId = progressId,
            replacement =
              ChatMessage.AiError(
                id = progressId,
                text = errorText,
                retryable = retryable,
                openSettings = isInvalidKey,
                mode = AiMode.CHAT,
              ),
          )
        }
    } catch (ce: CancellationException) {
      if (addedContextInfo && _chatContext.value == null) removeMessage(infoId)
      if (addedProgress) removeMessage(progressId)
      throw ce
    } catch (e: Exception) {
      val errorText = e.message?.takeIf { it.isNotBlank() } ?: MSG_PLANNING_FAILED
      _chatError.value = errorText
      val errorId = if (addedProgress) progressId else nextId("chat-err")
      if (addedContextInfo && _chatContext.value == null) removeMessage(infoId)
      chatPromptsByErrorId[errorId] = prompt
      if (addedProgress) {
        replaceMessage(
          targetId = progressId,
          replacement =
            ChatMessage.AiError(
              id = errorId,
              text = errorText,
              retryable = true,
              mode = AiMode.CHAT,
            ),
        )
      } else {
        appendMessage(
          ChatMessage.AiError(
            id = errorId,
            text = errorText,
            retryable = true,
            mode = AiMode.CHAT,
          )
        )
      }
    } finally {
      _isChatResponding.value = false
      chatJob = null
    }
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

      val existingRules =
        withContext(ioDispatcher) {
          runCatching { loadRules() }.getOrDefault(emptyList())
        }

      val batches =
        withContext(ioDispatcher) {
          if (existingRules.isNotEmpty()) {
            PayloadBuilder.buildBatches(root, entries, prompt, existingRules)
          } else {
            buildBatches(root, entries, prompt)
          }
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
            existingRules = existingRules,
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
          status = PlanBubbleStatus.PENDING,
          appliedSummary = null,
          rulesApplied = plan.rulesApplied,
          folderCaptions = plan.folderCaptions,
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
        activeApplyRunId = state.runId
        reviewApplyConfirmed = true
        _isApplying.value = true
        activePlanBubbleId?.let { id ->
          updatePlanBubble(id) { it.copy(status = PlanBubbleStatus.APPLYING) }
        }
      }
      is AiApplyState.Finished -> {
        if (state.runId == lastHandledApplyRunId) return
        lastHandledApplyRunId = state.runId
        val s = state.summary
        val summaryText = "moved ${s.moved}, renamed ${s.renamed}, trashed ${s.trashed}"
        val targetId = activePlanBubbleId
        activePlanBubbleId = null
        activeApplyRunId = null
        reviewApplyConfirmed = false
        _isApplying.value = false
        if (targetId != null) {
          plansByBubbleId.remove(targetId)
          updatePlanBubble(targetId) {
            it.copy(status = PlanBubbleStatus.APPLIED, appliedSummary = summaryText)
          }
        }
        refreshTrashSummary()
      }
      is AiApplyState.Error -> {
        if (state.message == lastHandledApplyError) return
        lastHandledApplyError = state.message
        val targetId = activePlanBubbleId
        activePlanBubbleId = null
        activeApplyRunId = null
        reviewApplyConfirmed = false
        _isApplying.value = false
        if (targetId != null) {
          plansByBubbleId.remove(targetId)
          updatePlanBubble(targetId) {
            it.copy(
              status = PlanBubbleStatus.APPLIED,
              appliedSummary = "Failed: ${state.message}",
            )
          }
        } else {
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

  private fun syncVisibleMessages() {
    _messages.value = if (_mode.value == AiMode.CHAT) _messagesChat.value else _messagesPlan.value
  }

  private fun appendMessage(message: ChatMessage) {
    if (message.mode == AiMode.CHAT) {
      _messagesChat.update { it + message }
    } else {
      _messagesPlan.update { it + message }
    }
    syncVisibleMessages()
  }

  private fun removeMessage(id: String) {
    _messagesPlan.update { list -> list.filterNot { it.id == id } }
    _messagesChat.update { list -> list.filterNot { it.id == id } }
    syncVisibleMessages()
  }

  private fun replaceMessage(targetId: String, replacement: ChatMessage) {
    val targetFlow = if (replacement.mode == AiMode.CHAT) _messagesChat else _messagesPlan
    targetFlow.update { list ->
      val index = list.indexOfFirst { it.id == targetId }
      if (index == -1) {
        list + replacement
      } else {
        list.toMutableList().apply { set(index, replacement) }
      }
    }
    syncVisibleMessages()
  }

  private fun updatePlanBubble(
    planBubbleId: String,
    transform: (ChatMessage.AiPlan) -> ChatMessage.AiPlan,
  ) {
    _messagesPlan.update { list ->
      val index = list.indexOfFirst { it.id == planBubbleId }
      val current = list.getOrNull(index) as? ChatMessage.AiPlan ?: return@update list
      val updated = transform(current)
      if (updated == current) {
        list
      } else {
        list.toMutableList().apply { set(index, updated) }
      }
    }
    syncVisibleMessages()
  }

  private fun updateProgressText(progressId: String, text: String) {
    _messagesPlan.update { list ->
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
    syncVisibleMessages()
  }

  private fun updateChatInfoText(infoId: String, text: String) {
    _messagesChat.update { list ->
      val index = list.indexOfFirst { it.id == infoId }
      if (index == -1) {
        list
      } else {
        val current = list[index]
        if (current is ChatMessage.AiInfo && current.text != text) {
          list.toMutableList().apply { set(index, current.copy(text = text)) }
        } else {
          list
        }
      }
    }
    syncVisibleMessages()
  }

  private fun nextId(prefix: String): String = "$prefix-${UUID.randomUUID()}"

  companion object {
    const val MSG_CHOOSE_FOLDER_FIRST = "Choose a folder first"
    const val MSG_ADD_API_KEY = "Add your API key in settings"
    const val MSG_SCANNING = "Scanning folder…"
    const val MSG_CHAT_READING_FOLDER = "Reading folder…"
    const val MSG_CHAT_THINKING = "Thinking…"
    const val MSG_SWITCHED_FROM_CHAT = "Switched from Chat — review your instruction and tap Send."
    const val MSG_PLAN_CANCELLED_SWITCH = "Planning cancelled — switched to Chat."
    const val MSG_CHAT_CANCELLED_SWITCH = "Response cancelled — switched to Plan."
    const val MAX_CHAT_HISTORY_TURNS = 10

    private val PLAN_INTENT_REGEX =
      Regex("""\b(move|rename|delete|trash|organize|sort|clean|apply\s+rules?|run\s+rules?)\b""", RegexOption.IGNORE_CASE)

    internal fun hasPlanIntent(userMessage: String): Boolean =
      PLAN_INTENT_REGEX.containsMatchIn(userMessage)
    const val MSG_NO_FILES_FOUND = "No files found in this folder"
    const val MSG_PARTIAL_FAILURE_WARNING =
      "Some batches failed — you can retry inside review"
    const val MSG_NOTHING_TO_DO = "AI found nothing to do with these files"
    const val MSG_PLAN_READY = "Plan ready"
    const val MSG_PLANNING_FAILED = "Planning failed — please try again"
    const val MSG_PLAN_MISSING = "Plan is no longer available. Please run again."
    const val MSG_CHOOSE_VALID_SUBFOLDER = "Choose a valid subfolder first"

    val Factory: ViewModelProvider.Factory =
      object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
          return AiChatViewModel(
            uiPreferences = ServiceLocator.aiUiPreferences,
            settingsRepository = ServiceLocator.aiSettingsRepository,
            planSessionHolder = ServiceLocator.aiPlanSessionHolder,
            generateJson = ServiceLocator.geminiClient::generateJson,
            loadRules = { ServiceLocator.ruleRepository.rules.first() },
            buildChatContext = ChatContextBuilder::build,
            chatWithContext = ServiceLocator.geminiClient::chat,
          ) as T
        }
      }
  }
}
