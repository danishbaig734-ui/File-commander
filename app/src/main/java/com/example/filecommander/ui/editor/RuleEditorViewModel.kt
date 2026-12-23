package com.example.filecommander.ui.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.filecommander.data.Condition
import com.example.filecommander.data.ConflictPolicy
import com.example.filecommander.data.Rule
import com.example.filecommander.data.RuleRepository
import com.example.filecommander.data.ServiceLocator
import com.example.filecommander.ui.common.FolderGuard
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Editable form state backing [RuleEditorScreen]. */
data class RuleEditorUiState(
  val ruleId: String = "",
  val isEditing: Boolean = false,
  val isLoading: Boolean = false,
  val isSaving: Boolean = false,
  val saved: Boolean = false,
  val name: String = "",
  val enabled: Boolean = true,
  val sourceFolders: List<String> = emptyList(),
  val destinationFolder: String = "",
  val recursive: Boolean = true,
  val conflictPolicy: ConflictPolicy = ConflictPolicy.RENAME,
  val conditions: List<Condition> = emptyList(),
  val hasUnsavedChanges: Boolean = false,
) {
  val isNameValid: Boolean
    get() = name.isNotBlank()

  val destinationGuardError: String?
    get() =
      destinationFolder.takeIf { it.isNotBlank() }?.let { path ->
        FolderGuard.check(path).takeUnless { it.allowed }?.reason
      }

  val sourceGuardError: String?
    get() =
      sourceFolders.firstNotNullOfOrNull { path ->
        FolderGuard.check(path).takeUnless { it.allowed }?.reason
      }

  val isSourcesValid: Boolean
    get() = sourceFolders.isNotEmpty() && sourceGuardError == null

  val isDestinationValid: Boolean
    get() = destinationFolder.isNotBlank() && destinationGuardError == null

  val isConditionsValid: Boolean
    get() =
      conditions.isNotEmpty() &&
        conditions.none { it is Condition.ExtensionIn && it.extensions.isEmpty() }

  val isValid: Boolean
    get() = isNameValid && isSourcesValid && isDestinationValid && isConditionsValid
}

private data class EditorSnapshot(
  val name: String,
  val sourceFolders: List<String>,
  val destinationFolder: String,
  val recursive: Boolean,
  val conflictPolicy: ConflictPolicy,
  val conditions: List<Condition>,
)

/** ViewModel managing rule creation, editing, validation, dirty tracking, and persistence. */
class RuleEditorViewModel(
  private val initialRuleId: String?,
  private val ruleRepository: RuleRepository,
) : ViewModel() {

  private val isEditing = !initialRuleId.isNullOrBlank()
  private var baseline =
    EditorSnapshot(
      name = "",
      sourceFolders = emptyList(),
      destinationFolder = "",
      recursive = true,
      conflictPolicy = ConflictPolicy.RENAME,
      conditions = emptyList(),
    )

  private val _uiState =
    MutableStateFlow(
      RuleEditorUiState(
        ruleId = initialRuleId.orEmpty(),
        isEditing = isEditing,
        isLoading = isEditing,
      )
    )
  val uiState: StateFlow<RuleEditorUiState> = _uiState.asStateFlow()

  init {
    if (isEditing && initialRuleId != null) {
      viewModelScope.launch {
        val loaded = ruleRepository.getRule(initialRuleId)
        if (loaded != null) {
          val normalizedConditions = normalizeExtensionConditions(loaded.conditions)
          baseline =
            EditorSnapshot(
              name = loaded.name,
              sourceFolders = loaded.sourceFolders,
              destinationFolder = loaded.destinationFolder,
              recursive = loaded.recursive,
              conflictPolicy = loaded.conflictPolicy,
              conditions = normalizedConditions,
            )
          _uiState.value =
            RuleEditorUiState(
              ruleId = loaded.id,
              isEditing = true,
              isLoading = false,
              name = loaded.name,
              enabled = loaded.enabled,
              sourceFolders = loaded.sourceFolders,
              destinationFolder = loaded.destinationFolder,
              recursive = loaded.recursive,
              conflictPolicy = loaded.conflictPolicy,
              conditions = normalizedConditions,
              hasUnsavedChanges = false,
            )
        } else {
          _uiState.update { it.copy(isLoading = false, isEditing = false, ruleId = "") }
        }
      }
    }
  }

  fun updateName(value: String) {
    updateForm { it.copy(name = value) }
  }

  fun setDestinationFolder(path: String) {
    updateForm { it.copy(destinationFolder = path) }
  }

  fun addSourceFolder(path: String) {
    if (path.isBlank()) return
    updateForm { state ->
      if (path in state.sourceFolders) state else state.copy(sourceFolders = state.sourceFolders + path)
    }
  }

  fun removeSourceFolder(path: String) {
    updateForm { state -> state.copy(sourceFolders = state.sourceFolders.filterNot { it == path }) }
  }

  fun setRecursive(recursive: Boolean) {
    updateForm { it.copy(recursive = recursive) }
  }

  fun setConflictPolicy(policy: ConflictPolicy) {
    updateForm { it.copy(conflictPolicy = policy) }
  }

  fun addCondition(condition: Condition) {
    updateForm { state -> state.copy(conditions = state.conditions + condition) }
  }

  fun updateConditionAt(index: Int, condition: Condition) {
    updateForm { state ->
      if (index !in state.conditions.indices) {
        state
      } else {
        state.copy(
          conditions = state.conditions.toMutableList().apply { this[index] = condition }
        )
      }
    }
  }

  fun removeConditionAt(index: Int) {
    updateForm { state ->
      if (index !in state.conditions.indices) {
        state
      } else {
        state.copy(conditions = state.conditions.toMutableList().apply { removeAt(index) })
      }
    }
  }

  fun save() {
    val current = _uiState.value
    if (!current.isValid || current.isSaving) return

    _uiState.update { it.copy(isSaving = true) }
    viewModelScope.launch {
      val rule =
        Rule(
          id = if (current.isEditing) current.ruleId else "",
          name = current.name.trim(),
          enabled = current.enabled,
          sourceFolders = current.sourceFolders,
          recursive = current.recursive,
          conditions = normalizeExtensionConditions(current.conditions),
          destinationFolder = current.destinationFolder.trim(),
          conflictPolicy = current.conflictPolicy,
        )
      ruleRepository.upsert(rule)
      _uiState.update { it.copy(isSaving = false, saved = true, hasUnsavedChanges = false) }
    }
  }

  private fun normalizeExtensionConditions(conditions: List<Condition>): List<Condition> =
    conditions.map { condition ->
      if (condition is Condition.ExtensionIn) {
        Condition.ExtensionIn(
          condition.extensions
            .map { it.trim().lowercase(Locale.ROOT).trimStart('.') }
            .filter { it.isNotEmpty() }
            .toSet()
        )
      } else {
        condition
      }
    }

  private fun updateForm(transform: (RuleEditorUiState) -> RuleEditorUiState) {
    _uiState.update { current ->
      val updated = transform(current)
      val snapshot =
        EditorSnapshot(
          name = updated.name,
          sourceFolders = updated.sourceFolders,
          destinationFolder = updated.destinationFolder,
          recursive = updated.recursive,
          conflictPolicy = updated.conflictPolicy,
          conditions = updated.conditions,
        )
      updated.copy(hasUnsavedChanges = snapshot != baseline)
    }
  }

  class Factory(private val ruleId: String?) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      return RuleEditorViewModel(
        initialRuleId = ruleId,
        ruleRepository = ServiceLocator.ruleRepository,
      ) as T
    }
  }
}
