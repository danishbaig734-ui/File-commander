package com.example.filecommander.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.filecommander.data.Condition
import com.example.filecommander.data.ConflictPolicy
import com.example.filecommander.ui.common.FolderPickerDialog
import com.example.filecommander.ui.common.isDestinationInsideSource
import com.example.filecommander.ui.common.toSummaryLabel
import kotlinx.coroutines.launch

private enum class ActiveFolderPicker {
  NONE,
  SOURCE,
  DESTINATION,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RuleEditorScreen(
  ruleId: String?,
  onNavigateBack: () -> Unit,
  modifier: Modifier = Modifier,
  viewModel: RuleEditorViewModel =
    viewModel(key = ruleId ?: "new_rule", factory = RuleEditorViewModel.Factory(ruleId)),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  var activePicker by remember { mutableStateOf(ActiveFolderPicker.NONE) }
  var showConditionSheet by remember { mutableStateOf(false) }
  var showDiscardDialog by remember { mutableStateOf(false) }
  var showLoopWarningDialog by remember { mutableStateOf(false) }
  var pendingScrollToConditionIndex by remember { mutableStateOf<Int?>(null) }
  val scrollState = rememberScrollState()
  val snackbarHostState = remember { SnackbarHostState() }
  val coroutineScope = rememberCoroutineScope()
  val invalidExtensionMessage = stringResource(R.string.extensions_invalid_snackbar)

  val handleSaveClick: () -> Unit = {
    if (isDestinationInsideSource(uiState.destinationFolder, uiState.sourceFolders)) {
      showLoopWarningDialog = true
    } else {
      viewModel.save()
    }
  }

  LaunchedEffect(uiState.saved) {
    if (uiState.saved) {
      onNavigateBack()
    }
  }

  val handleBack: () -> Unit = {
    if (uiState.hasUnsavedChanges) {
      showDiscardDialog = true
    } else {
      onNavigateBack()
    }
  }

  BackHandler(enabled = uiState.hasUnsavedChanges) { showDiscardDialog = true }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = MaterialTheme.colorScheme.background,
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    topBar = {
      TopAppBar(
        title = {
          Text(
            text =
              if (uiState.isEditing) {
                stringResource(R.string.editor_title_edit)
              } else {
                stringResource(R.string.editor_title_new)
              },
            style = MaterialTheme.typography.titleLarge,
          )
        },
        navigationIcon = {
          IconButton(onClick = handleBack, modifier = Modifier.testTag("editor_back_button")) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = stringResource(R.string.cd_navigate_back),
            )
          }
        },
        actions = {
          if (uiState.isSaving) {
            CircularProgressIndicator(
              modifier = Modifier.padding(end = 16.dp).size(22.dp),
              strokeWidth = 2.5.dp,
            )
          } else {
            IconButton(
              onClick = handleSaveClick,
              enabled = uiState.isValid,
              modifier = Modifier.testTag("editor_save_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = stringResource(R.string.editor_save),
                tint =
                  if (uiState.isValid) {
                    MaterialTheme.colorScheme.primary
                  } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                  },
              )
            }
          }
        },
        colors =
          TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            titleContentColor = MaterialTheme.colorScheme.onBackground,
          ),
      )
    },
  ) { innerPadding ->
    if (uiState.isLoading) {
      Box(
        modifier = Modifier.fillMaxSize().padding(innerPadding),
        contentAlignment = Alignment.Center,
      ) {
        CircularProgressIndicator()
      }
    } else {
      Box(
        modifier = Modifier.fillMaxSize().padding(innerPadding),
        contentAlignment = Alignment.TopCenter,
      ) {
        Column(
          modifier =
            Modifier.widthIn(max = 600.dp)
              .fillMaxSize()
              .verticalScroll(scrollState)
              .padding(horizontal = 16.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          // Rule Name
          OutlinedTextField(
            value = uiState.name,
            onValueChange = viewModel::updateName,
            label = { Text(stringResource(R.string.editor_name_label)) },
            placeholder = { Text(stringResource(R.string.editor_name_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("editor_name_input"),
            shape = RoundedCornerShape(14.dp),
          )

          // Destination Folder
          SectionCard(title = stringResource(R.string.editor_destination_label)) {
            if (uiState.destinationFolder.isNotBlank()) {
              Text(
                text = uiState.destinationFolder,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
            } else {
              Text(
                text = stringResource(R.string.editor_destination_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }

            uiState.destinationGuardError?.let { errorMsg ->
              Text(
                text = errorMsg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("editor_destination_guard_error"),
              )
            }

            OutlinedButton(
              onClick = { activePicker = ActiveFolderPicker.DESTINATION },
              modifier =
                Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("editor_pick_destination"),
              shape = RoundedCornerShape(12.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.FolderOpen,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                text =
                  if (uiState.destinationFolder.isBlank()) {
                    stringResource(R.string.editor_choose_destination)
                  } else {
                    stringResource(R.string.editor_change_destination)
                  }
              )
            }
          }

          // Source Folders
          SectionCard(title = stringResource(R.string.editor_sources_label)) {
            if (uiState.sourceFolders.isEmpty()) {
              Text(
                text = stringResource(R.string.editor_sources_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            } else {
              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                uiState.sourceFolders.forEach { folderPath ->
                  Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                  ) {
                    Row(
                      modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                      )
                      Text(
                        text = folderPath,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                      )
                      IconButton(
                        onClick = { viewModel.removeSourceFolder(folderPath) },
                        modifier = Modifier.testTag("editor_remove_source"),
                      ) {
                        Icon(
                          imageVector = Icons.Rounded.DeleteOutline,
                          contentDescription = stringResource(R.string.cd_remove_folder),
                          tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                    }
                  }
                }
              }
            }

            uiState.sourceGuardError?.let { errorMsg ->
              Text(
                text = errorMsg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("editor_source_guard_error"),
              )
            }

            FilledTonalButton(
              onClick = { activePicker = ActiveFolderPicker.SOURCE },
              modifier = Modifier.heightIn(min = 48.dp).testTag("editor_add_source_button"),
              shape = RoundedCornerShape(12.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(text = stringResource(R.string.editor_add_folder))
            }
          }

          // Recursive Switch + Conflict Policy
          SectionCard(title = stringResource(R.string.editor_options_label)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = stringResource(R.string.editor_recursive_title),
                  style = MaterialTheme.typography.bodyLarge,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = stringResource(R.string.editor_recursive_desc),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Switch(
                checked = uiState.recursive,
                onCheckedChange = viewModel::setRecursive,
                modifier = Modifier.testTag("editor_recursive_switch"),
              )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text(
                text = stringResource(R.string.editor_conflict_policy_label),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
              SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val policies = ConflictPolicy.entries
                policies.forEachIndexed { index, policy ->
                  val labelRes =
                    when (policy) {
                      ConflictPolicy.SKIP -> R.string.policy_skip
                      ConflictPolicy.OVERWRITE -> R.string.policy_overwrite
                      ConflictPolicy.RENAME -> R.string.policy_rename
                    }
                  SegmentedButton(
                    selected = uiState.conflictPolicy == policy,
                    onClick = { viewModel.setConflictPolicy(policy) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = policies.size),
                    label = { Text(text = stringResource(labelRes), maxLines = 1) },
                    modifier = Modifier.testTag("editor_policy_${policy.name.lowercase()}"),
                  )
                }
              }
            }
          }

          // Conditions
          SectionCard(title = stringResource(R.string.editor_conditions_label)) {
            if (uiState.conditions.isEmpty()) {
              Text(
                text = stringResource(R.string.editor_conditions_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            } else {
              Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                uiState.conditions.forEachIndexed { index, condition ->
                  val isEmptyExtensions =
                    condition is Condition.ExtensionIn && condition.extensions.isEmpty()
                  val bringIntoViewRequester = remember { BringIntoViewRequester() }

                  LaunchedEffect(pendingScrollToConditionIndex, uiState.conditions.size) {
                    if (pendingScrollToConditionIndex == index) {
                      bringIntoViewRequester.bringIntoView()
                      pendingScrollToConditionIndex = null
                    }
                  }

                  Column(
                    modifier =
                      Modifier.fillMaxWidth().bringIntoViewRequester(bringIntoViewRequester),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                  ) {
                    Surface(
                      modifier = Modifier.fillMaxWidth().testTag("editor_condition_card_$index"),
                      shape = RoundedCornerShape(14.dp),
                      color = MaterialTheme.colorScheme.surfaceContainerLow,
                      border =
                        BorderStroke(
                          width = 1.dp,
                          color =
                            if (isEmptyExtensions) {
                              MaterialTheme.colorScheme.error
                            } else {
                              MaterialTheme.colorScheme.outlineVariant
                            },
                        ),
                    ) {
                      Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                      ) {
                        Row(
                          modifier = Modifier.fillMaxWidth(),
                          verticalAlignment = Alignment.CenterVertically,
                          horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                          Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.testTag("editor_condition_chip_$index"),
                          ) {
                            Text(
                              text = condition.toSummaryLabel(),
                              style = MaterialTheme.typography.labelMedium,
                              color = MaterialTheme.colorScheme.onSurfaceVariant,
                              maxLines = 1,
                              overflow = TextOverflow.Ellipsis,
                              modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                          }
                          IconButton(
                            onClick = { viewModel.removeConditionAt(index) },
                            modifier = Modifier.testTag("editor_remove_condition_$index"),
                          ) {
                            Icon(
                              imageVector = Icons.Rounded.Close,
                              contentDescription = stringResource(R.string.cd_remove_condition),
                              tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                          }
                        }

                        if (condition is Condition.ExtensionIn) {
                          ExtensionsEditor(
                            extensions = condition.extensions,
                            onChange = { nextExtensions ->
                              viewModel.updateConditionAt(
                                index,
                                Condition.ExtensionIn(nextExtensions),
                              )
                            },
                            onInvalidInput = {
                              coroutineScope.launch {
                                snackbarHostState.showSnackbar(
                                  message = invalidExtensionMessage,
                                  duration = SnackbarDuration.Short,
                                )
                              }
                            },
                          )
                        }
                      }
                    }

                    if (isEmptyExtensions) {
                      Text(
                        text = stringResource(R.string.extensions_empty_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier =
                          Modifier.padding(horizontal = 4.dp)
                            .testTag("editor_condition_error_$index"),
                      )
                    }
                  }
                }
              }
            }

            FilledTonalButton(
              onClick = { showConditionSheet = true },
              modifier = Modifier.heightIn(min = 48.dp).testTag("editor_add_condition_button"),
              shape = RoundedCornerShape(12.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(text = stringResource(R.string.editor_add_condition))
            }
          }

          // Validation helper text
          if (!uiState.isValid) {
            val missing = buildList {
              if (!uiState.isNameValid) add(stringResource(R.string.editor_missing_name))
              if (!uiState.isSourcesValid) add(stringResource(R.string.editor_missing_source))
              if (!uiState.isDestinationValid) add(stringResource(R.string.editor_missing_dest))
              if (!uiState.isConditionsValid) add(stringResource(R.string.editor_missing_condition))
            }
            val guardError = uiState.destinationGuardError ?: uiState.sourceGuardError
            Text(
              text =
                guardError
                  ?: stringResource(R.string.editor_validation_hint, missing.joinToString(", ")),
              style = MaterialTheme.typography.bodySmall,
              color =
                if (guardError != null) {
                  MaterialTheme.colorScheme.error
                } else {
                  MaterialTheme.colorScheme.onSurfaceVariant
                },
              modifier = Modifier.padding(horizontal = 4.dp),
            )
          }

          Spacer(modifier = Modifier.heightIn(min = 24.dp))
        }
      }
    }
  }

  when (activePicker) {
    ActiveFolderPicker.SOURCE -> {
      FolderPickerDialog(
        title = stringResource(R.string.folder_picker_source_title),
        initialPath = uiState.sourceFolders.lastOrNull(),
        onDismiss = { activePicker = ActiveFolderPicker.NONE },
        onFolderSelected = { path ->
          viewModel.addSourceFolder(path)
          activePicker = ActiveFolderPicker.NONE
        },
      )
    }
    ActiveFolderPicker.DESTINATION -> {
      FolderPickerDialog(
        title = stringResource(R.string.folder_picker_dest_title),
        initialPath = uiState.destinationFolder.takeIf { it.isNotBlank() },
        onDismiss = { activePicker = ActiveFolderPicker.NONE },
        onFolderSelected = { path ->
          viewModel.setDestinationFolder(path)
          activePicker = ActiveFolderPicker.NONE
        },
      )
    }
    ActiveFolderPicker.NONE -> Unit
  }

  if (showConditionSheet) {
    AddConditionBottomSheet(
      onDismiss = { showConditionSheet = false },
      onAddCondition = { condition ->
        val newIndex = uiState.conditions.size
        viewModel.addCondition(condition)
        pendingScrollToConditionIndex = newIndex
      },
    )
  }

  if (showDiscardDialog) {
    AlertDialog(
      onDismissRequest = { showDiscardDialog = false },
      title = { Text(text = stringResource(R.string.editor_discard_title)) },
      text = { Text(text = stringResource(R.string.editor_discard_body)) },
      confirmButton = {
        TextButton(
          onClick = {
            showDiscardDialog = false
            onNavigateBack()
          },
          colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
          modifier = Modifier.testTag("editor_confirm_discard"),
        ) {
          Text(text = stringResource(R.string.editor_discard_confirm))
        }
      },
      dismissButton = {
        TextButton(onClick = { showDiscardDialog = false }) {
          Text(text = stringResource(R.string.editor_keep_editing))
        }
      },
    )
  }

  if (showLoopWarningDialog) {
    AlertDialog(
      onDismissRequest = { showLoopWarningDialog = false },
      title = { Text(text = stringResource(R.string.editor_loop_warning_title)) },
      text = { Text(text = stringResource(R.string.editor_loop_warning_body)) },
      confirmButton = {
        TextButton(
          onClick = {
            showLoopWarningDialog = false
            viewModel.save()
          },
          modifier = Modifier.testTag("editor_confirm_loop_save"),
        ) {
          Text(text = stringResource(R.string.editor_loop_save_anyway))
        }
      },
      dismissButton = {
        TextButton(onClick = { showLoopWarningDialog = false }) {
          Text(text = stringResource(R.string.common_cancel))
        }
      },
    )
  }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(18.dp),
    color = MaterialTheme.colorScheme.surface,
    tonalElevation = 1.dp,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
      )
      content()
    }
  }
}
