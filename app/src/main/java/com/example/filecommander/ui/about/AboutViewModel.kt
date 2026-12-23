package com.example.filecommander.ui.about

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.filecommander.update.GitHubUpdateClient
import com.example.filecommander.update.ReleaseInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Live update-check state rendered inside the About / Hub screen. */
sealed class UpdateState {
  data object Idle : UpdateState()

  data object Checking : UpdateState()

  data class UpToDate(val currentVersion: String) : UpdateState()

  data class Available(
    val currentVersion: String,
    val release: ReleaseInfo,
    val isBuildTag: Boolean = false,
  ) : UpdateState()

  data class Error(val message: String) : UpdateState()
}

/** ViewModel managing silent first-open and manual GitHub Release update checks. */
class AboutViewModel(
  private val fetchLatestRelease: suspend () -> Result<ReleaseInfo>,
  val currentVersion: String = BuildConfig.VERSION_NAME,
) : ViewModel() {

  private val _updateState = MutableStateFlow<UpdateState>(UpdateState.Idle)
  val updateState: StateFlow<UpdateState> = _updateState.asStateFlow()

  private var hasAutoChecked = false
  private var checkJob: Job? = null

  /** Performs a single automatic check the first time the About tab becomes visible. */
  fun autoCheckIfNeeded() {
    if (hasAutoChecked) return
    hasAutoChecked = true
    checkForUpdates()
  }

  /** Manually checks GitHub Releases for a newer APK / build tag. */
  fun checkForUpdates() {
    if (_updateState.value is UpdateState.Checking || checkJob?.isActive == true) return
    _updateState.value = UpdateState.Checking

    checkJob =
      viewModelScope.launch {
        try {
          val result = fetchLatestRelease()
          result.fold(
            onSuccess = { release ->
              val isAvailable =
                GitHubUpdateClient.isUpdateAvailable(
                  currentVersion = currentVersion,
                  tagName = release.tagName,
                )
              if (isAvailable) {
                val isBuildTag = GitHubUpdateClient.parseSemver(release.tagName) == null
                _updateState.value =
                  UpdateState.Available(
                    currentVersion = currentVersion,
                    release = release,
                    isBuildTag = isBuildTag,
                  )
              } else {
                _updateState.value = UpdateState.UpToDate(currentVersion = currentVersion)
              }
            },
            onFailure = { err ->
              _updateState.value =
                UpdateState.Error(
                  err.message?.takeIf { it.isNotBlank() } ?: "Unable to check for updates."
                )
            },
          )
        } catch (ce: CancellationException) {
          throw ce
        } catch (e: Exception) {
          _updateState.value =
            UpdateState.Error(
              e.message?.takeIf { it.isNotBlank() } ?: "Unable to check for updates."
            )
        } finally {
          checkJob = null
        }
      }
  }

  override fun onCleared() {
    checkJob?.cancel()
    super.onCleared()
  }

  companion object {
    val Factory: ViewModelProvider.Factory =
      object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
          val client = GitHubUpdateClient()
          return AboutViewModel(
            fetchLatestRelease = client::checkLatestRelease,
            currentVersion = BuildConfig.VERSION_NAME,
          ) as T
        }
      }
  }
}
