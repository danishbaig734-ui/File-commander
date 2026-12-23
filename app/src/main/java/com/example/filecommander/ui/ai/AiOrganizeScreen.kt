package com.example.filecommander.ui.ai

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.filecommander.ai.trash.TrashManager
import com.example.filecommander.ui.common.FolderPickerDialog
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiOrganizeScreen(
  onOpenSettings: () -> Unit,
  onOpenTrash: (String) -> Unit,
  onNavigateToReview: () -> Unit,
  modifier: Modifier = Modifier,
  viewModel: AiOrganizeViewModel = viewModel(factory = AiOrganizeViewModel.Factory),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val lifecycleOwner = LocalLifecycleOwner.current
  var showFolderPicker by remember { mutableStateOf(false) }
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val chooseFolderFirst = stringResource(R.string.trash_choose_folder_first)
  val chooseFolderLabel = stringResource(R.string.ai_organize_choose_folder)

  DisposableEffect(lifecycleOwner, viewModel) {
    viewModel.refreshTrashSummary()
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        viewModel.refreshTrashSummary()
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  val handleOpenTrash: () -> Unit = {
    val folder = uiState.selectedFolder
    if (!folder.isNullOrBlank()) {
      onOpenTrash(folder)
    } else {
      scope.launch {
        val result =
          snackbarHostState.showSnackbar(
            message = chooseFolderFirst,
            actionLabel = chooseFolderLabel,
          )
        if (result == SnackbarResult.ActionPerformed) {
          showFolderPicker = true
        }
      }
    }
  }

  LaunchedEffect(uiState.readyForReviewEvent) {
    if (uiState.readyForReviewEvent) {
      viewModel.consumeReviewNavigation()
      onNavigateToReview()
    }
  }

  val presetPrompts =
    listOf(
      stringResource(R.string.ai_preset_sort_docs),
      stringResource(R.string.ai_preset_marksheets),
      stringResource(R.string.ai_preset_clean_names),
      stringResource(R.string.ai_preset_trash_dupes),
    )

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = MaterialTheme.colorScheme.background,
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(
              text = stringResource(R.string.ai_organize_title),
              style = MaterialTheme.typography.titleLarge,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = stringResource(R.string.ai_organize_subtitle),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        },
        actions = {
          IconButton(
            onClick = handleOpenTrash,
            modifier = Modifier.testTag("ai_trash_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.DeleteOutline,
              contentDescription = stringResource(R.string.cd_ai_trash),
            )
          }
          AiSettingsActionIcon(onClick = onOpenSettings)
        },
        colors =
          TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
          ),
      )
    },
  ) { innerPadding ->
    Box(
      modifier = Modifier.fillMaxSize().padding(innerPadding).imePadding(),
      contentAlignment = Alignment.TopCenter,
    ) {
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .widthIn(max = 600.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        // Folder & recursive card
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.surfaceContainerLow,
          tonalElevation = 1.dp,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(44.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector =
                      if (uiState.selectedFolder != null) {
                        Icons.Rounded.Folder
                      } else {
                        Icons.Rounded.FolderOpen
                      },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp),
                  )
                }
              }

              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = stringResource(R.string.ai_organize_folder_label),
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = uiState.selectedFolder ?: stringResource(R.string.ai_organize_no_folder),
                  style = MaterialTheme.typography.bodyMedium,
                  color =
                    if (uiState.selectedFolder != null) {
                      MaterialTheme.colorScheme.onSurface
                    } else {
                      MaterialTheme.colorScheme.onSurfaceVariant
                    },
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.testTag("ai_selected_folder_text"),
                )
              }

              FilledTonalButton(
                onClick = { showFolderPicker = true },
                enabled = !uiState.isBusy,
                modifier = Modifier.heightIn(min = 48.dp).testTag("ai_choose_folder_button"),
              ) {
                Text(
                  text =
                    stringResource(
                      if (uiState.selectedFolder != null) {
                        R.string.ai_organize_change_folder
                      } else {
                        R.string.ai_organize_choose_folder
                      }
                    ),
                  maxLines = 1,
                )
              }
            }

            Row(
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = stringResource(R.string.ai_organize_recursive_title),
                  style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                  text = stringResource(R.string.ai_organize_recursive_desc),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Switch(
                checked = uiState.recursive,
                onCheckedChange = viewModel::onRecursiveChanged,
                enabled = !uiState.isBusy,
                modifier = Modifier.testTag("ai_recursive_switch"),
              )
            }

            if (uiState.trashSummary.fileCount > 0 && !uiState.selectedFolder.isNullOrBlank()) {
              val sizeText =
                remember(uiState.trashSummary.totalSizeBytes) {
                  TrashManager.formatBytes(uiState.trashSummary.totalSizeBytes)
                }
              val summaryText =
                if (uiState.trashSummary.fileCount == 1) {
                  stringResource(R.string.trash_summary_single, sizeText)
                } else {
                  stringResource(
                    R.string.trash_summary_banner,
                    uiState.trashSummary.fileCount,
                    sizeText,
                  )
                }
              Surface(
                onClick = handleOpenTrash,
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                modifier =
                  Modifier.fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("ai_trash_summary_banner"),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                  )
                  Text(
                    text = summaryText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f),
                  )
                  Text(
                    text = stringResource(R.string.apply_open_trash),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                  )
                }
              }
            }
          }
        }

        // Instruction & presets card
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.surfaceContainerLow,
          tonalElevation = 1.dp,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            OutlinedTextField(
              value = uiState.instruction,
              onValueChange = viewModel::onInstructionChanged,
              enabled = !uiState.isBusy,
              label = { Text(text = stringResource(R.string.ai_organize_instruction_label)) },
              placeholder = {
                Text(text = stringResource(R.string.ai_organize_instruction_placeholder))
              },
              minLines = 3,
              maxLines = 6,
              modifier = Modifier.fillMaxWidth().testTag("ai_instruction_input"),
            )

            Text(
              text = stringResource(R.string.ai_organize_presets_label),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            FlowRow(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              presetPrompts.forEachIndexed { index, preset ->
                AssistChip(
                  onClick = { viewModel.onPresetSelected(preset) },
                  enabled = !uiState.isBusy,
                  label = { Text(text = preset) },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("ai_preset_chip_$index"),
                )
              }
            }
          }
        }

        // Missing API key callout
        AnimatedVisibility(visible = !uiState.hasApiKey, enter = fadeIn(), exit = fadeOut()) {
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth().testTag("ai_missing_key_banner"),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.Key,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(22.dp),
              )
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = stringResource(R.string.ai_organize_missing_key_title),
                  style = MaterialTheme.typography.titleSmall,
                  color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Text(
                  text = stringResource(R.string.ai_organize_missing_key_body),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                )
              }
              TextButton(
                onClick = onOpenSettings,
                modifier = Modifier.heightIn(min = 48.dp).testTag("ai_add_api_key_button"),
              ) {
                Text(text = stringResource(R.string.ai_organize_add_api_key))
              }
            }
          }
        }

        // Primary Plan CTA / Active Progress Card
        if (uiState.isBusy) {
          PlanningProgressCard(
            phase = uiState.phase,
            onCancel = viewModel::cancelPlanning,
          )
        } else {
          Button(
            onClick = viewModel::startPlanning,
            enabled = uiState.canStartPlanning,
            modifier =
              Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("ai_plan_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.AutoAwesome,
              contentDescription = null,
              modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = stringResource(R.string.ai_organize_plan_cta))
          }
        }

        // Inline phase messages (empty folder, cancelled, error)
        when (val phase = uiState.phase) {
          AiPlanningPhase.EmptyFolder -> {
            InlinePhaseBanner(
              icon = Icons.Rounded.FolderOff,
              text = stringResource(R.string.ai_organize_no_files_found),
              isError = false,
              testTag = "ai_empty_folder_message",
            )
          }

          AiPlanningPhase.Cancelled -> {
            InlinePhaseBanner(
              icon = Icons.Rounded.Close,
              text = stringResource(R.string.ai_organize_cancelled),
              isError = false,
              testTag = "ai_cancelled_message",
            )
          }

          is AiPlanningPhase.Error -> {
            InlinePhaseBanner(
              icon = Icons.Rounded.ErrorOutline,
              text = phase.message,
              isError = true,
              testTag = "ai_error_message",
            )
          }

          else -> Unit
        }
      }
    }
  }

  if (showFolderPicker) {
    FolderPickerDialog(
      title = stringResource(R.string.ai_organize_choose_folder),
      initialPath = uiState.selectedFolder,
      onDismiss = { showFolderPicker = false },
      onFolderSelected = { selected ->
        viewModel.onFolderSelected(selected)
        showFolderPicker = false
      },
    )
  }
}

@Composable
private fun PlanningProgressCard(
  phase: AiPlanningPhase,
  onCancel: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
    modifier = modifier.fillMaxWidth().testTag("ai_planning_progress_card"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        CircularProgressIndicator(
          modifier = Modifier.size(22.dp),
          strokeWidth = 2.5.dp,
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          when (phase) {
            is AiPlanningPhase.Scanning -> {
              Text(
                text = stringResource(R.string.ai_organize_scanning, phase.filesFound),
                style = MaterialTheme.typography.titleSmall,
              )
            }

            is AiPlanningPhase.Planning -> {
              Text(
                text =
                  stringResource(
                    R.string.ai_organize_batch_summary,
                    phase.totalFiles,
                    phase.totalBatches,
                  ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
              )
              Text(
                text =
                  stringResource(
                    R.string.ai_organize_planning_batch,
                    phase.currentBatch,
                    phase.totalBatches,
                  ),
                style = MaterialTheme.typography.titleSmall,
              )
            }

            else -> Unit
          }
        }
      }

      if (phase is AiPlanningPhase.Planning && phase.totalBatches > 0) {
        LinearProgressIndicator(
          progress = {
            (phase.currentBatch.toFloat() / phase.totalBatches.toFloat()).coerceIn(0f, 1f)
          },
          modifier = Modifier.fillMaxWidth(),
        )
      } else {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
      }

      OutlinedButton(
        onClick = onCancel,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ai_cancel_plan_button"),
      ) {
        Text(text = stringResource(R.string.common_cancel))
      }
    }
  }
}

@Composable
private fun InlinePhaseBanner(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  text: String,
  isError: Boolean,
  testTag: String,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = MaterialTheme.shapes.medium,
    color =
      if (isError) {
        MaterialTheme.colorScheme.errorContainer
      } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
      },
    modifier = modifier.fillMaxWidth().testTag(testTag),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint =
          if (isError) {
            MaterialTheme.colorScheme.error
          } else {
            MaterialTheme.colorScheme.onSurfaceVariant
          },
        modifier = Modifier.size(20.dp),
      )
      Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color =
          if (isError) {
            MaterialTheme.colorScheme.onErrorContainer
          } else {
            MaterialTheme.colorScheme.onSurface
          },
      )
    }
  }
}
