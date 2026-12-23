package com.example.filecommander.ui.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.filecommander.ai.AiSettingsRepository
import com.example.filecommander.ai.AiUiPreferences
import com.example.filecommander.ai.FileScan
import com.example.filecommander.ai.PayloadBuilder
import com.example.filecommander.ai.plan.AiPlanSession
import com.example.filecommander.ai.plan.AiPlanSessionHolder
import com.example.filecommander.ai.plan.Planner
import com.example.filecommander.ai.trash.TrashManager
import com.example.filecommander.ai.trash.TrashSummary
import com.example.filecommander.data.Rule
import com.example.filecommander.data.ServiceLocator
import java.nio.file.Paths
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Progress state rendered while scanning or calling Gemini for plan batches. */
sealed interface AiPlanningPhase {
  data object Idle : AiPlanningPhase

  data class Scanning(val filesFound: Int) : AiPlanningPhase

  data class Planning(
    val totalFiles: Int,
    val currentBatch: Int,
    val totalBatches: Int,
  ) : AiPlanningPhase

  data object EmptyFolder : AiPlanningPhase

  data object Cancelled : AiPlanningPhase

  data class Error(val message: String) : AiPlanningPhase
}

data class AiOrganizeUiState(
  val selectedFolder: String? = null,
  val recursive: Boolean = false,
  val instruction: String = "",
  val hasApiKey: Boolean = false,
  val trashSummary: TrashSummary = TrashSummary(fileCount = 0, totalSizeBytes = 0L),
  val phase: AiPlanningPhase = AiPlanningPhase.Idle,
  val readyForReviewEvent: Boolean = false,
) {
  val isBusy: Boolean
    get() = phase is AiPlanningPhase.Scanning || phase is AiPlanningPhase.Planning

  val canStartPlanning: Boolean
    get() =
      !selectedFolder.isNullOrBlank() &&
        instruction.isNotBlank() &&
        hasApiKey &&
        !isBusy
}

class AiOrganizeViewModel(
  private val aiUiPreferences: AiUiPreferences,
  private val aiSettingsRepository: AiSettingsRepository,
  private val planner: Planner,
  private val sessionHolder: AiPlanSessionHolder,
  private val loadRules: suspend () -> List<Rule> = { emptyList() },
) : ViewModel() {

  private val _uiState = MutableStateFlow(AiOrganizeUiState())
  val uiState: StateFlow<AiOrganizeUiState> = _uiState.asStateFlow()

  private var planningJob: Job? = null
  private val cancelFlag = AtomicBoolean(false)

  init {
    viewModelScope.launch {
      aiUiPreferences.lastFolder.collect { folder ->
        _uiState.update { it.copy(selectedFolder = folder) }
      }
    }
    viewModelScope.launch {
      aiUiPreferences.recursive.collect { recursive ->
        _uiState.update { it.copy(recursive = recursive) }
      }
    }
    viewModelScope.launch {
      aiSettingsRepository.apiKey.collect { key ->
        _uiState.update { it.copy(hasApiKey = !key.isNullOrBlank()) }
      }
    }
    refreshTrashSummary()
  }

  fun refreshTrashSummary() {
    viewModelScope.launch {
      val summary =
        try {
          TrashManager.loadSummary()
        } catch (_: Exception) {
          TrashSummary(0, 0L)
        }
      _uiState.update { it.copy(trashSummary = summary) }
    }
  }

  fun onFolderSelected(path: String) {
    viewModelScope.launch {
      aiUiPreferences.setLastFolder(path)
      _uiState.update {
        it.copy(
          selectedFolder = path,
          phase = if (it.phase is AiPlanningPhase.EmptyFolder || it.phase is AiPlanningPhase.Error) {
            AiPlanningPhase.Idle
          } else {
            it.phase
          },
        )
      }
    }
  }

  fun onRecursiveChanged(enabled: Boolean) {
    viewModelScope.launch {
      aiUiPreferences.setRecursive(enabled)
      _uiState.update { it.copy(recursive = enabled) }
    }
  }

  fun onInstructionChanged(value: String) {
    _uiState.update {
      it.copy(
        instruction = value,
        phase = if (it.phase is AiPlanningPhase.Error || it.phase is AiPlanningPhase.Cancelled) {
          AiPlanningPhase.Idle
        } else {
          it.phase
        },
      )
    }
  }

  fun onPresetSelected(preset: String) {
    onInstructionChanged(preset)
  }

  fun startPlanning() {
    val snapshot = _uiState.value
    val folderPath = snapshot.selectedFolder?.takeIf { it.isNotBlank() } ?: return
    val instruction = snapshot.instruction.trim()
    if (instruction.isEmpty() || !snapshot.hasApiKey || snapshot.isBusy) return

    cancelFlag.set(false)
    planningJob?.cancel()
    planningJob =
      viewModelScope.launch {
        try {
          val root = Paths.get(folderPath)
          _uiState.update { it.copy(phase = AiPlanningPhase.Scanning(filesFound = 0)) }

          val entries =
            withContext(Dispatchers.IO) {
              FileScan.scan(
                root = root,
                recursive = snapshot.recursive,
                onProgress = { count ->
                  if (!cancelFlag.get()) {
                    _uiState.update { state ->
                      if (state.phase is AiPlanningPhase.Scanning) {
                        state.copy(phase = AiPlanningPhase.Scanning(filesFound = count))
                      } else {
                        state
                      }
                    }
                  }
                },
              )
            }

          if (cancelFlag.get()) {
            _uiState.update { it.copy(phase = AiPlanningPhase.Cancelled) }
            return@launch
          }

          if (entries.isEmpty()) {
            _uiState.update { it.copy(phase = AiPlanningPhase.EmptyFolder) }
            return@launch
          }

          val existingRules =
            withContext(Dispatchers.IO) {
              runCatching { loadRules() }.getOrDefault(emptyList())
            }

          val batchCount =
            withContext(Dispatchers.Default) {
              PayloadBuilder.buildBatches(root, entries, instruction, existingRules).size
            }

          _uiState.update {
            it.copy(
              phase =
                AiPlanningPhase.Planning(
                  totalFiles = entries.size,
                  currentBatch = 1,
                  totalBatches = batchCount.coerceAtLeast(1),
                )
            )
          }

          val plan =
            withContext(Dispatchers.IO) {
              planner.plan(
                root = root,
                entries = entries,
                userInstruction = instruction,
                onBatch = { current, total ->
                  if (!cancelFlag.get()) {
                    _uiState.update { state ->
                      state.copy(
                        phase =
                          AiPlanningPhase.Planning(
                            totalFiles = entries.size,
                            currentBatch = current,
                            totalBatches = total,
                          )
                      )
                    }
                  }
                },
                isCancelled = { cancelFlag.get() },
                existingRules = existingRules,
              )
            }

          if (cancelFlag.get()) {
            _uiState.update { it.copy(phase = AiPlanningPhase.Cancelled) }
            return@launch
          }

          sessionHolder.setSession(
            AiPlanSession(
              plan = plan,
              entries = entries,
              userInstruction = instruction,
              recursive = snapshot.recursive,
            )
          )
          _uiState.update {
            it.copy(
              phase = AiPlanningPhase.Idle,
              readyForReviewEvent = true,
            )
          }
        } catch (_: CancellationException) {
          _uiState.update { it.copy(phase = AiPlanningPhase.Cancelled) }
        } catch (e: Exception) {
          _uiState.update {
            it.copy(
              phase = AiPlanningPhase.Error(e.message ?: "Unable to build AI plan")
            )
          }
        }
      }
  }

  fun cancelPlanning() {
    cancelFlag.set(true)
    planningJob?.cancel()
    planningJob = null
    _uiState.update { it.copy(phase = AiPlanningPhase.Cancelled) }
  }

  fun consumeReviewNavigation() {
    _uiState.update { it.copy(readyForReviewEvent = false) }
  }

  companion object {
    val Factory: ViewModelProvider.Factory =
      object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
          AiOrganizeViewModel(
            aiUiPreferences = ServiceLocator.aiUiPreferences,
            aiSettingsRepository = ServiceLocator.aiSettingsRepository,
            planner = Planner(ServiceLocator.geminiClient),
            sessionHolder = ServiceLocator.aiPlanSessionHolder,
            loadRules = { ServiceLocator.ruleRepository.rules.first() },
          )
            as T
      }
  }
}
