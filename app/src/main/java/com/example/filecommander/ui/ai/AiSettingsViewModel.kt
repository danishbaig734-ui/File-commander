package com.example.filecommander.ui.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.filecommander.ai.AiSettingsRepository
import com.example.filecommander.ai.GeminiClient
import com.example.filecommander.data.ServiceLocator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Result state rendered inline after pressing "Test connection". */
sealed interface ConnectionTestResult {
  data class Success(val message: String) : ConnectionTestResult

  data class Error(val message: String) : ConnectionTestResult
}

/** One-shot snackbar event emitted by [AiSettingsViewModel]. */
enum class AiSettingsFeedback {
  SAVED,
  KEY_CLEARED,
}

data class AiSettingsUiState(
  val apiKeyInput: String = "",
  val modelInput: String = AiSettingsRepository.DEFAULT_MODEL,
  val hasSavedKey: Boolean = false,
  val savedModel: String = AiSettingsRepository.DEFAULT_MODEL,
  val isLoaded: Boolean = false,
  val isSaving: Boolean = false,
  val isTesting: Boolean = false,
  val hasUnsavedChanges: Boolean = false,
  val testResult: ConnectionTestResult? = null,
  val showClearConfirmDialog: Boolean = false,
  val feedback: AiSettingsFeedback? = null,
)

/**
 * ViewModel managing Gemini API key and model configuration for AI Organize.
 *
 * Security note: never logs the API key value.
 */
class AiSettingsViewModel(
  private val settingsRepository: AiSettingsRepository,
  private val geminiClient: GeminiClient,
) : ViewModel() {

  private var savedApiKey: String = ""

  private val _uiState = MutableStateFlow(AiSettingsUiState())
  val uiState: StateFlow<AiSettingsUiState> = _uiState.asStateFlow()

  init {
    viewModelScope.launch {
      val initialKey = settingsRepository.apiKey.first().orEmpty()
      val initialModel =
        settingsRepository.model.first().ifBlank { AiSettingsRepository.DEFAULT_MODEL }
      savedApiKey = initialKey
      _uiState.update {
        it.copy(
          apiKeyInput = initialKey,
          modelInput = initialModel,
          hasSavedKey = initialKey.isNotBlank(),
          savedModel = initialModel,
          isLoaded = true,
          hasUnsavedChanges = false,
        )
      }
    }
  }

  fun onApiKeyChanged(value: String) {
    _uiState.update { current ->
      current.copy(
        apiKeyInput = value,
        hasUnsavedChanges = isDirty(value, current.modelInput),
        testResult = null,
      )
    }
  }

  fun onModelChanged(value: String) {
    _uiState.update { current ->
      current.copy(
        modelInput = value,
        hasUnsavedChanges = isDirty(current.apiKeyInput, value),
        testResult = null,
      )
    }
  }

  fun onSelectModelPreset(presetModel: String) {
    onModelChanged(presetModel)
  }

  fun saveSettings() {
    val current = _uiState.value
    if (current.isSaving || current.isTesting) return
    viewModelScope.launch {
      _uiState.update { it.copy(isSaving = true) }
      try {
        persistCurrentInputs(current.apiKeyInput, current.modelInput)
        _uiState.update { it.copy(feedback = AiSettingsFeedback.SAVED) }
      } finally {
        _uiState.update { it.copy(isSaving = false) }
      }
    }
  }

  fun testConnection() {
    val current = _uiState.value
    if (current.isTesting || current.isSaving) return
    viewModelScope.launch {
      _uiState.update { it.copy(isTesting = true, testResult = null) }
      try {
        if (current.hasUnsavedChanges || !current.isLoaded) {
          persistCurrentInputs(current.apiKeyInput, current.modelInput)
        }
        val result = geminiClient.testConnection()
        val testResult =
          result.fold(
            onSuccess = { text -> ConnectionTestResult.Success(text) },
            onFailure = { error ->
              ConnectionTestResult.Error(error.message ?: "Connection failed")
            },
          )
        _uiState.update { it.copy(testResult = testResult) }
      } finally {
        _uiState.update { it.copy(isTesting = false) }
      }
    }
  }

  fun requestClearKey() {
    _uiState.update { it.copy(showClearConfirmDialog = true) }
  }

  fun dismissClearKeyDialog() {
    _uiState.update { it.copy(showClearConfirmDialog = false) }
  }

  fun confirmClearKey() {
    viewModelScope.launch {
      _uiState.update { it.copy(showClearConfirmDialog = false, isSaving = true) }
      try {
        settingsRepository.clearKey()
        savedApiKey = ""
        _uiState.update { current ->
          current.copy(
            apiKeyInput = "",
            hasSavedKey = false,
            hasUnsavedChanges = isDirty("", current.modelInput),
            testResult = null,
            feedback = AiSettingsFeedback.KEY_CLEARED,
          )
        }
      } finally {
        _uiState.update { it.copy(isSaving = false) }
      }
    }
  }

  fun consumeFeedback() {
    _uiState.update { it.copy(feedback = null) }
  }

  private suspend fun persistCurrentInputs(rawKey: String, rawModel: String) {
    val trimmedKey = rawKey.trim()
    val effectiveModel = rawModel.trim().ifEmpty { AiSettingsRepository.DEFAULT_MODEL }
    settingsRepository.setApiKey(trimmedKey)
    settingsRepository.setModel(effectiveModel)
    savedApiKey = trimmedKey
    _uiState.update {
      it.copy(
        apiKeyInput = trimmedKey,
        modelInput = effectiveModel,
        hasSavedKey = trimmedKey.isNotEmpty(),
        savedModel = effectiveModel,
        hasUnsavedChanges = false,
      )
    }
  }

  private fun isDirty(apiKeyInput: String, modelInput: String): Boolean {
    val effectiveModel = modelInput.trim().ifEmpty { AiSettingsRepository.DEFAULT_MODEL }
    return apiKeyInput.trim() != savedApiKey || effectiveModel != _uiState.value.savedModel
  }

  companion object {
    val Factory: ViewModelProvider.Factory =
      object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
          AiSettingsViewModel(
            settingsRepository = ServiceLocator.aiSettingsRepository,
            geminiClient = ServiceLocator.geminiClient,
          )
            as T
      }
  }
}
