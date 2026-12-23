package com.example.filecommander.ui.ai.trash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.filecommander.ai.trash.TrashItem
import com.example.filecommander.ai.trash.TrashManager
import com.example.filecommander.ai.trash.TrashRun
import com.example.filecommander.ui.common.FolderGuard
import java.nio.file.Path
import java.nio.file.Paths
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
  val rootPath: String = "",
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

class TrashViewModel(private val rootPathString: String) : ViewModel() {

  private val rootPath: Path? =
    rootPathString.takeIf { it.isNotBlank() }?.let { runCatching { Paths.get(it) }.getOrNull() }

  private val _uiState =
    MutableStateFlow(
      TrashUiState(
        rootPath = rootPathString,
        trashFolderPath = rootPath?.let { TrashManager.trashRoot(it).toString() }.orEmpty(),
      )
    )
  val uiState: StateFlow<TrashUiState> = _uiState.asStateFlow()

  init {
    refresh()
  }

  fun refresh() {
    val root = rootPath
    if (root == null) {
      _uiState.update { it.copy(isLoading = false, runs = emptyList()) }
      return
    }
    val rootCheck = FolderGuard.check(root)
    if (!rootCheck.allowed) {
      _uiState.update {
        it.copy(
          isLoading = false,
          runs = emptyList(),
          feedback = TrashFeedback.Message(rootCheck.reason ?: FolderGuard.REASON_ROOT),
        )
      }
      return
    }
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true) }
      val runs = TrashManager.loadRuns(root)
      _uiState.update {
        it.copy(
          runs = runs,
          isLoading = false,
        )
      }
    }
  }

  fun restoreItem(item: TrashItem) {
    val root = rootPath ?: return
    val rootCheck = FolderGuard.check(root)
    if (!rootCheck.allowed) {
      _uiState.update {
        it.copy(feedback = TrashFeedback.Message(rootCheck.reason ?: FolderGuard.REASON_ROOT))
      }
      return
    }
    if (_uiState.value.isBusy) return
    val itemKey = item.trashedFile.toString()

    viewModelScope.launch {
      _uiState.update {
        it.copy(
          isBusy = true,
          itemErrors = it.itemErrors - itemKey,
        )
      }
      val result = TrashManager.restoreItem(root, item)
      val refreshedRuns = TrashManager.loadRuns(root)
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
    val root = rootPath ?: return
    val rootCheck = FolderGuard.check(root)
    if (!rootCheck.allowed) {
      _uiState.update {
        it.copy(feedback = TrashFeedback.Message(rootCheck.reason ?: FolderGuard.REASON_ROOT))
      }
      return
    }
    if (_uiState.value.isBusy) return

    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true) }
      val result = TrashManager.restoreRun(root, run)
      val refreshedRuns = TrashManager.loadRuns(root)
      val newErrors = mutableMapOf<String, String>()
      val itemsByRel = run.items.associateBy { it.originalRelativePath }
      for ((relPath, reason) in result.failures) {
        val key = itemsByRel[relPath]?.trashedFile?.toString() ?: relPath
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
    val root = rootPath ?: return
    val rootCheck = FolderGuard.check(root)
    if (!rootCheck.allowed) {
      _uiState.update {
        it.copy(
          showEmptyConfirmDialog = false,
          feedback = TrashFeedback.Message(rootCheck.reason ?: FolderGuard.REASON_ROOT),
        )
      }
      return
    }
    viewModelScope.launch {
      _uiState.update { it.copy(showEmptyConfirmDialog = false, isBusy = true) }
      TrashManager.emptyTrash(root)
      val refreshedRuns = TrashManager.loadRuns(root)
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

  class Factory(private val rootPath: String) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = TrashViewModel(rootPath) as T
  }
}
