package com.example.filecommander.ui.ai.trash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.filecommander.ai.trash.TrashItem
import com.example.filecommander.ai.trash.TrashManager
import com.example.filecommander.ai.trash.TrashRun
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface TrashFeedback {
  data class Restored(val count: Int) : TrashFeedback

  data object Emptied : TrashFeedback

  data class Message(val text: String) : TrashFeedback
}

data class TrashUiState(
  val trashFolderPath: String = "",
  val runs: List<TrashRun> = emptyList(),
  val isLoading: Boolean = true,
  val isBusy: Boolean = false,
  val showEmptyConfirmDialog: Boolean = false,
  val itemErrors: Map<String, String> = emptyMap(),
  val feedback: TrashFeedback? = null,
) {
  val totalFiles: Int
    get() = runs.sumOf { it.fileCount }

  val totalSizeBytes: Long
    get() = runs.sumOf { it.totalSizeBytes }
}

/** Manages state for the single unified global Trash screen. */
class TrashViewModel : ViewModel() {

  private val _uiState =
    MutableStateFlow(
      TrashUiState(
        trashFolderPath = TrashManager.getUnifiedTrashRootOrNull()?.toString().orEmpty(),
      )
    )
  val uiState: StateFlow<TrashUiState> = _uiState.asStateFlow()

  init {
    refresh()
  }

  fun refresh() {
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          isLoading = true,
          trashFolderPath = TrashManager.getUnifiedTrashRootOrNull()?.toString().orEmpty(),
        )
      }
      val runs = TrashManager.loadRuns()
      _uiState.update {
        it.copy(
          runs = runs,
          isLoading = false,
        )
      }
    }
  }

  fun restoreItem(item: TrashItem) {
    if (_uiState.value.isBusy) return
    val itemKey = item.trashedFile.toString()

    viewModelScope.launch {
      _uiState.update {
        it.copy(
          isBusy = true,
          itemErrors = it.itemErrors - itemKey,
        )
      }
      val result = TrashManager.restoreItem(item)
      val refreshedRuns = TrashManager.loadRuns()
      _uiState.update { state ->
        result.fold(
          onSuccess = {
            state.copy(
              runs = refreshedRuns,
              isBusy = false,
              feedback = TrashFeedback.Restored(1),
            )
          },
          onFailure = { error ->
            state.copy(
              runs = refreshedRuns,
              isBusy = false,
              itemErrors =
                state.itemErrors + (itemKey to (error.message ?: "Unable to restore file")),
            )
          },
        )
      }
    }
  }

  fun restoreAllInRun(run: TrashRun) {
    if (_uiState.value.isBusy) return

    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true) }
      val result = TrashManager.restoreRun(run)
      val refreshedRuns = TrashManager.loadRuns()
      val newErrors = mutableMapOf<String, String>()
      val itemsByLabel =
        run.items.associateBy { it.originalAbsolutePath.ifBlank { it.originalRelativePath } }
      for ((label, reason) in result.failures) {
        val key = itemsByLabel[label]?.trashedFile?.toString() ?: label
        newErrors[key] = reason
      }
      _uiState.update { state ->
        state.copy(
          runs = refreshedRuns,
          isBusy = false,
          itemErrors = state.itemErrors + newErrors,
          feedback =
            if (result.restored > 0) {
              TrashFeedback.Restored(result.restored)
            } else if (result.failures.isNotEmpty()) {
              TrashFeedback.Message(result.failures.first().second)
            } else {
              null
            },
        )
      }
    }
  }

  fun requestEmptyTrash() {
    if (_uiState.value.totalFiles > 0 && !_uiState.value.isBusy) {
      _uiState.update { it.copy(showEmptyConfirmDialog = true) }
    }
  }

  fun dismissEmptyTrashDialog() {
    _uiState.update { it.copy(showEmptyConfirmDialog = false) }
  }

  fun confirmEmptyTrash() {
    viewModelScope.launch {
      _uiState.update { it.copy(showEmptyConfirmDialog = false, isBusy = true) }
      TrashManager.emptyTrash()
      val refreshedRuns = TrashManager.loadRuns()
      _uiState.update {
        it.copy(
          runs = refreshedRuns,
          isBusy = false,
          itemErrors = emptyMap(),
          feedback = TrashFeedback.Emptied,
        )
      }
    }
  }

  fun consumeFeedback() {
    _uiState.update { it.copy(feedback = null) }
  }

  companion object {
    val Factory: ViewModelProvider.Factory =
      object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = TrashViewModel() as T
      }
  }
}
