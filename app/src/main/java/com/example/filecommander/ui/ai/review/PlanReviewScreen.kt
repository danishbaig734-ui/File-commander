package com.example.filecommander.ui.ai.review

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.filecommander.service.AiPlanHolder
import com.example.filecommander.service.FileManagementService
import com.example.filecommander.ui.common.FolderPickerDialog
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlanReviewScreen(
  onNavigateBack: () -> Unit,
  onNavigateToApply: () -> Unit,
  modifier: Modifier = Modifier,
  viewModel: PlanReviewViewModel = viewModel(factory = PlanReviewViewModel.Factory),
) {
  val context = androidx.compose.ui.platform.LocalContext.current
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }

  var folderPickerForFileId by remember { mutableStateOf<Int?>(null) }
  var renameDialogItem by remember { mutableStateOf<ReviewItem?>(null) }
  var skippedExpanded by remember { mutableStateOf(false) }

  val handleBack: () -> Unit = {
    if (uiState.hasModifications) {
      viewModel.requestDiscard()
    } else {
      onNavigateBack()
    }
  }

  BackHandler(onBack = handleBack)

  LaunchedEffect(uiState.feedbackMessage) {
    val msg = uiState.feedbackMessage ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(msg)
    viewModel.consumeFeedback()
  }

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
              text = stringResource(R.string.review_title),
              style = MaterialTheme.typography.titleLarge,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = stringResource(R.string.review_subtitle),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        },
        navigationIcon = {
          IconButton(
            onClick = handleBack,
            modifier = Modifier.testTag("review_back_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = stringResource(R.string.cd_navigate_back),
            )
          }
        },
        colors =
          TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
          ),
      )
    },
    bottomBar = {
      if (uiState.hasSession) {
        Surface(
          modifier = Modifier.fillMaxWidth(),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
          tonalElevation = 2.dp,
          shadowElevation = 6.dp,
        ) {
          Box(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
          ) {
            val count = uiState.applyCount
            Button(
              onClick = {
                val runId = UUID.randomUUID().toString()
                val ops = viewModel.buildFileOps(runId)
                if (ops.isNotEmpty()) {
                  AiPlanHolder.put(runId, ops)
                  FileManagementService.startAiApply(context, runId)
                  onNavigateToApply()
                }
              },
              enabled = count > 0,
              modifier =
                Modifier.fillMaxWidth()
                  .widthIn(max = 600.dp)
                  .heightIn(min = 50.dp)
                  .testTag("review_apply_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(8.dp))
              Text(text = stringResource(R.string.review_apply_cta, count))
            }
          }
        }
      }
    },
  ) { innerPadding ->
    if (!uiState.hasSession) {
      Box(
        modifier = Modifier.fillMaxSize().padding(innerPadding).padding(32.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = stringResource(R.string.review_empty_session),
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      return@Scaffold
    }

    val groupedMoves =
      remember(uiState.items) {
        uiState.moveItems.groupBy { it.destRelative.orEmpty() }
      }
    val renameItems = remember(uiState.items) { uiState.renameItems }
    val trashItems = remember(uiState.items) { uiState.trashItems }
    val unrecognizedItems = remember(uiState.items) { uiState.unrecognizedItems }
    val unmentionedItems = remember(uiState.items) { uiState.unmentionedItems }

    Box(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      contentAlignment = Alignment.TopCenter,
    ) {
      LazyColumn(
        modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp).testTag("review_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        // Header summary card
        item(key = "header_summary") {
          ReviewSummaryCard(uiState = uiState)
        }

        // Folders to create chips
        item(key = "folders_to_create") {
          FoldersToCreateSection(
            folders = uiState.folders,
            removedFoldersStillUsed = uiState.removedFoldersStillUsed,
            onRemoveFolder = viewModel::removeFolderChip,
          )
        }

        // 1. Moves grouped by destination
        if (groupedMoves.isNotEmpty()) {
          item(key = "section_moves") {
            SectionHeader(
              title = stringResource(R.string.review_section_moves),
              count = groupedMoves.values.sumOf { it.size },
            )
          }
          groupedMoves.forEach { (dest, groupItems) ->
            item(key = "move_header_$dest") {
              Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Folder,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(18.dp),
                )
                Text(
                  text = stringResource(R.string.review_move_group_header, dest, groupItems.size),
                  style = MaterialTheme.typography.titleSmall,
                  color = MaterialTheme.colorScheme.primary,
                  fontWeight = FontWeight.Medium,
                )
              }
            }
            items(items = groupItems, key = { "move_${it.fileId}" }) { item ->
              ActionItemRow(
                item = item,
                planFolders = uiState.folders,
                showDestinationChip = true,
                onToggleChecked = { checked -> viewModel.toggleChecked(item.fileId, checked) },
                onSelectFolder = { folder -> viewModel.setMoveDestination(item.fileId, folder) },
                onBrowseFolder = { folderPickerForFileId = item.fileId },
                onRenameClick = { renameDialogItem = item },
              )
            }
          }
        }

        // 2. Renames (in place)
        if (renameItems.isNotEmpty()) {
          item(key = "section_renames") {
            SectionHeader(
              title = stringResource(R.string.review_section_renames),
              count = renameItems.size,
            )
          }
          items(items = renameItems, key = { "rename_${it.fileId}" }) { item ->
            ActionItemRow(
              item = item,
              planFolders = uiState.folders,
              showDestinationChip = false,
              onToggleChecked = { checked -> viewModel.toggleChecked(item.fileId, checked) },
              onSelectFolder = {},
              onBrowseFolder = {},
              onRenameClick = { renameDialogItem = item },
            )
          }
        }

        // 3. Trash
        if (trashItems.isNotEmpty()) {
          item(key = "section_trash") {
            SectionHeader(
              title = stringResource(R.string.review_section_trash),
              count = trashItems.size,
              isDestructive = true,
            )
          }
          items(items = trashItems, key = { "trash_${it.fileId}" }) { item ->
            TrashItemRow(
              item = item,
              onToggleChecked = { checked -> viewModel.toggleChecked(item.fileId, checked) },
            )
          }
        }

        // 4. Unrecognized
        if (unrecognizedItems.isNotEmpty()) {
          item(key = "section_unrecognized") {
            SectionHeader(
              title = stringResource(R.string.review_section_unrecognized),
              count = unrecognizedItems.size,
            )
          }
          items(items = unrecognizedItems, key = { "unrec_${it.fileId}" }) { item ->
            UnassignedItemRow(
              item = item,
              noteText = null,
              planFolders = uiState.folders,
              onToggleChecked = { checked -> viewModel.toggleChecked(item.fileId, checked) },
              onAssignFolder = { folder -> viewModel.setMoveDestination(item.fileId, folder) },
              onAssignBrowseFolder = { folderPickerForFileId = item.fileId },
              onAssignRename = { renameDialogItem = item },
              onAssignTrash = { viewModel.assignTrash(item.fileId) },
              onAssignKeep = { viewModel.assignKeep(item.fileId) },
            )
          }
        }

        // 5. Not mentioned by AI
        if (unmentionedItems.isNotEmpty()) {
          item(key = "section_unmentioned") {
            SectionHeader(
              title = stringResource(R.string.review_section_unmentioned),
              count = unmentionedItems.size,
            )
          }
          items(items = unmentionedItems, key = { "unment_${it.fileId}" }) { item ->
            UnassignedItemRow(
              item = item,
              noteText = stringResource(R.string.review_unmentioned_note),
              planFolders = uiState.folders,
              onToggleChecked = { checked -> viewModel.toggleChecked(item.fileId, checked) },
              onAssignFolder = { folder -> viewModel.setMoveDestination(item.fileId, folder) },
              onAssignBrowseFolder = { folderPickerForFileId = item.fileId },
              onAssignRename = { renameDialogItem = item },
              onAssignTrash = { viewModel.assignTrash(item.fileId) },
              onAssignKeep = { viewModel.assignKeep(item.fileId) },
            )
          }
        }

        // 6. Skipped AI suggestions (rejections + failed batches)
        if (uiState.skippedCount > 0) {
          item(key = "section_skipped") {
            SkippedSuggestionsCard(
              uiState = uiState,
              expanded = skippedExpanded,
              onToggleExpanded = { skippedExpanded = !skippedExpanded },
              onRetryFailedBatches = viewModel::retryFailedBatches,
            )
          }
        }
      }
    }
  }

  // Folder picker strictly constrained to subfolders inside the scanned root
  val activePickerFileId = folderPickerForFileId
  val rootPathString = uiState.root?.toAbsolutePath()?.toString()
  if (activePickerFileId != null && rootPathString != null) {
    FolderPickerDialog(
      title = stringResource(R.string.review_new_folder_picker_title),
      initialPath = rootPathString,
      rootPath = rootPathString,
      allowSelectingRoot = false,
      onDismiss = { folderPickerForFileId = null },
      onFolderSelected = { selectedAbs ->
        viewModel.setMoveDestinationAbsolute(activePickerFileId, selectedAbs)
        folderPickerForFileId = null
      },
    )
  }

  renameDialogItem?.let { item ->
    RenameFileDialog(
      item = item,
      onDismiss = { renameDialogItem = null },
      onConfirm = { newBase ->
        viewModel.setRenameBase(item.fileId, newBase)
        renameDialogItem = null
      },
    )
  }

  if (uiState.showDiscardDialog) {
    AlertDialog(
      onDismissRequest = viewModel::dismissDiscardDialog,
      title = { Text(text = stringResource(R.string.review_discard_title)) },
      text = { Text(text = stringResource(R.string.review_discard_body)) },
      confirmButton = {
        TextButton(
          onClick = {
            viewModel.dismissDiscardDialog()
            onNavigateBack()
          },
          modifier = Modifier.testTag("review_discard_confirm"),
        ) {
          Text(
            text = stringResource(R.string.review_discard_confirm),
            color = MaterialTheme.colorScheme.error,
          )
        }
      },
      dismissButton = {
        TextButton(
          onClick = viewModel::dismissDiscardDialog,
          modifier = Modifier.testTag("review_discard_cancel"),
        ) {
          Text(text = stringResource(R.string.review_keep_reviewing))
        }
      },
    )
  }
}

@Composable
private fun ReviewSummaryCard(
  uiState: PlanReviewUiState,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
    modifier = modifier.fillMaxWidth().testTag("review_summary_card"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.AutoAwesome,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(20.dp),
        )
        Text(
          text = uiState.summary.ifBlank { stringResource(R.string.review_title) },
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
      }
      Text(
        text =
          stringResource(
            R.string.review_counts_format,
            uiState.moveCount,
            uiState.renameCount,
            uiState.trashCount,
            uiState.keepCount,
            uiState.unrecognizedCount,
            uiState.unmentionedCount,
          ),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f),
        modifier = Modifier.testTag("review_counts_text"),
      )
      Text(
        text = stringResource(R.string.review_folders_count, uiState.folders.size),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FoldersToCreateSection(
  folders: List<String>,
  removedFoldersStillUsed: List<String>,
  onRemoveFolder: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  if (folders.isEmpty() && removedFoldersStillUsed.isEmpty()) return

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Text(
      text = stringResource(R.string.review_folders_title),
      style = MaterialTheme.typography.labelLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FlowRow(
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      folders.forEach { folder ->
        InputChip(
          selected = false,
          onClick = { onRemoveFolder(folder) },
          label = { Text(text = folder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
          leadingIcon = {
            Icon(
              imageVector = Icons.Rounded.Folder,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
          },
          trailingIcon = {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = stringResource(R.string.cd_remove_plan_folder, folder),
              modifier = Modifier.size(16.dp),
            )
          },
          modifier = Modifier.heightIn(min = 48.dp).testTag("review_folder_chip_$folder"),
        )
      }
    }
    if (removedFoldersStillUsed.isNotEmpty()) {
      Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
        modifier = Modifier.fillMaxWidth().testTag("review_removed_folder_warning"),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector = Icons.Rounded.WarningAmber,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text =
              stringResource(
                R.string.review_removed_folder_warning,
                removedFoldersStillUsed.joinToString(", "),
              ),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
          )
        }
      }
    }
  }
}

@Composable
private fun SkippedSuggestionsCard(
  uiState: PlanReviewUiState,
  expanded: Boolean,
  onToggleExpanded: () -> Unit,
  onRetryFailedBatches: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = modifier.fillMaxWidth().testTag("review_skipped_card"),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onToggleExpanded)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.WarningAmber,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(18.dp),
        )
        Text(
          text = stringResource(R.string.review_section_skipped, uiState.skippedCount),
          style = MaterialTheme.typography.titleSmall,
          modifier = Modifier.weight(1f),
        )
        Icon(
          imageVector =
            if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
          contentDescription = null,
        )
      }

      AnimatedVisibility(visible = expanded) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (uiState.failedBatches.isNotEmpty()) {
            Text(
              text =
                stringResource(
                  R.string.review_failed_batches_label,
                  uiState.failedBatches.joinToString(", "),
                ),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.error,
            )
            OutlinedButton(
              onClick = onRetryFailedBatches,
              enabled = !uiState.isRetryingBatches,
              modifier = Modifier.heightIn(min = 48.dp).testTag("review_retry_batches_button"),
            ) {
              if (uiState.isRetryingBatches) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = stringResource(R.string.review_retrying_batches))
              } else {
                Icon(
                  imageVector = Icons.Rounded.Refresh,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = stringResource(R.string.review_retry_failed_batches))
              }
            }
          }

          uiState.rejections.forEach { rejection ->
            Surface(
              shape = MaterialTheme.shapes.small,
              color = MaterialTheme.colorScheme.surfaceContainerLow,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.fillMaxWidth().padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
              ) {
                Text(
                  text =
                    if (rejection.fileId != null) {
                      "#${rejection.fileId} — ${rejection.reason}"
                    } else {
                      rejection.reason
                    },
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = rejection.raw,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
          }
        }
      }
    }
  }
}
