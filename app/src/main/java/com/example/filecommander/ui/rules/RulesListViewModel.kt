package com.example.filecommander.ui.rules

import android.content.ContentResolver
import android.net.Uri
import android.os.Environment
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.filecommander.data.BackupImportResult
import com.example.filecommander.data.Condition
import com.example.filecommander.data.ConflictPolicy
import com.example.filecommander.data.Rule
import com.example.filecommander.data.RuleRepository
import com.example.filecommander.data.ServiceLocator
import com.example.filecommander.data.decodeAndValidateRulesBackup
import com.example.filecommander.data.encodeRulesBackup
import com.example.filecommander.engine.dryRun
import com.example.filecommander.ui.common.formatByteSize
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** ViewModel backing [RulesListScreen] with loading state, CRUD actions, dry run, and debug seeding. */
class RulesListViewModel(private val ruleRepository: RuleRepository) : ViewModel() {

  private val _isLoading = MutableStateFlow(true)
  val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

  val rules: StateFlow<List<Rule>> =
    ruleRepository.rules
      .onEach { _isLoading.value = false }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
      )

  private val _runningDryRunRuleId = MutableStateFlow<String?>(null)
  val runningDryRunRuleId: StateFlow<String?> = _runningDryRunRuleId.asStateFlow()

  private val _pendingImportDialog = MutableStateFlow<BackupImportResult?>(null)
  val pendingImportDialog: StateFlow<BackupImportResult?> = _pendingImportDialog.asStateFlow()

  private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
  val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

  fun toggleEnabled(ruleId: String, enabled: Boolean) {
    viewModelScope.launch { ruleRepository.setEnabled(ruleId, enabled) }
  }

  fun duplicateRule(rule: Rule) {
    viewModelScope.launch {
      ruleRepository.upsert(
        rule.copy(
          id = "",
          name = "${rule.name} (Copy)",
        )
      )
    }
  }

  fun deleteRule(ruleId: String) {
    viewModelScope.launch { ruleRepository.delete(ruleId) }
  }

  /** Debug-only helper seeding two starter rules targeting standard external storage folders. */
  fun seedSampleRules() {
    viewModelScope.launch {
      val root = Environment.getExternalStorageDirectory()
      val downloads = File(root, "Download").absolutePath
      val camera = File(root, "Pictures/Camera").absolutePath
      val docsPdfs = File(root, "Documents/PDFs").absolutePath

      ruleRepository.upsert(
        Rule(
          id = "",
          name = "Large Photos",
          enabled = true,
          sourceFolders = listOf(downloads),
          recursive = true,
          conditions =
            listOf(
              Condition.ExtensionIn(setOf("jpg", "jpeg")),
              Condition.SizeGreaterThan(1024L * 1024L),
            ),
          destinationFolder = camera,
          conflictPolicy = ConflictPolicy.RENAME,
        )
      )
      ruleRepository.upsert(
        Rule(
          id = "",
          name = "Archive PDFs",
          enabled = true,
          sourceFolders = listOf(downloads),
          recursive = false,
          conditions = listOf(Condition.ExtensionIn(setOf("pdf"))),
          destinationFolder = docsPdfs,
          conflictPolicy = ConflictPolicy.RENAME,
        )
      )
      _snackbarMessages.tryEmit("Added 2 sample rules")
    }
  }

  /** Runs `engine.dryRun` on a single rule (even if toggled off) and emits a snackbar summary. */
  fun runDryRun(rule: Rule) {
    if (_runningDryRunRuleId.value != null) return
    _runningDryRunRuleId.value = rule.id
    viewModelScope.launch {
      try {
        val summary =
          withContext(Dispatchers.IO) {
            dryRun(listOf(rule.copy(enabled = true))).firstOrNull()
          }
        val message =
          if (summary == null || summary.matchCount == 0) {
            "0 files, 0 B would move"
          } else {
            val noun = if (summary.matchCount == 1) "file" else "files"
            "${summary.matchCount} $noun, ${formatByteSize(summary.totalBytes)} would move"
          }
        _snackbarMessages.tryEmit(message)
      } catch (e: Exception) {
        _snackbarMessages.tryEmit(e.message ?: "Dry run failed")
      } finally {
        _runningDryRunRuleId.value = null
      }
    }
  }

  fun notifyMessage(message: String) {
    _snackbarMessages.tryEmit(message)
  }

  fun exportRules(
    contentResolver: ContentResolver,
    uri: Uri,
    formatSuccessMessage: (Int) -> String,
    emptyMessage: String,
    errorMessage: String,
  ) {
    viewModelScope.launch {
      try {
        val allRules = ruleRepository.rules.first()
        if (allRules.isEmpty()) {
          _snackbarMessages.tryEmit(emptyMessage)
          return@launch
        }
        val payload = encodeRulesBackup(allRules)
        withContext(Dispatchers.IO) {
          val stream = contentResolver.openOutputStream(uri)
            ?: throw IOException("Unable to open destination file")
          stream.use { out ->
            out.write(payload.toByteArray(Charsets.UTF_8))
            out.flush()
          }
        }
        _snackbarMessages.tryEmit(formatSuccessMessage(allRules.size))
      } catch (_: IOException) {
        _snackbarMessages.tryEmit(errorMessage)
      } catch (_: SecurityException) {
        _snackbarMessages.tryEmit(errorMessage)
      }
    }
  }

  fun importRulesFromUri(
    contentResolver: ContentResolver,
    uri: Uri,
    errorMessage: String,
  ) {
    viewModelScope.launch {
      try {
        val rawJson =
          withContext(Dispatchers.IO) {
            contentResolver.openInputStream(uri)?.use { stream ->
              stream.bufferedReader(Charsets.UTF_8).readText()
            }
          }
        if (rawJson == null) {
          _snackbarMessages.tryEmit(errorMessage)
          return@launch
        }
        _pendingImportDialog.value = decodeAndValidateRulesBackup(rawJson)
      } catch (_: IOException) {
        _snackbarMessages.tryEmit(errorMessage)
      } catch (_: SecurityException) {
        _snackbarMessages.tryEmit(errorMessage)
      }
    }
  }

  fun dismissImportDialog() {
    _pendingImportDialog.value = null
  }

  fun confirmImportReplace(importedRules: List<Rule>, successMessage: String) {
    _pendingImportDialog.value = null
    viewModelScope.launch {
      ruleRepository.replaceAll(importedRules)
      _snackbarMessages.tryEmit(successMessage)
    }
  }

  fun confirmImportMerge(importedRules: List<Rule>, successMessage: String) {
    _pendingImportDialog.value = null
    viewModelScope.launch {
      ruleRepository.addAll(importedRules)
      _snackbarMessages.tryEmit(successMessage)
    }
  }

  companion object {
    val Factory: ViewModelProvider.Factory =
      object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
          return RulesListViewModel(ServiceLocator.ruleRepository) as T
        }
      }
  }
}
