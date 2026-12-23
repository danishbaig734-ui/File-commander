package com.example.filecommander.ui.ai.trash

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.filecommander.ai.trash.TrashItem
import com.example.filecommander.ai.trash.TrashManager
import com.example.filecommander.ai.trash.TrashRun
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(
  rootPath: String,
  onNavigateBack: () -> Unit,
  modifier: Modifier = Modifier,
  viewModel: TrashViewModel =
    viewModel(key = "trash_$rootPath", factory = TrashViewModel.Factory(rootPath)),
) {
  val context = LocalContext.current
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()

  val pathCopiedText = stringResource(R.string.trash_path_copied)
  val emptiedText = stringResource(R.string.trash_emptied_snackbar)
  val restoredTemplate = stringResource(R.string.trash_restored_snackbar)

  LaunchedEffect(uiState.feedback) {
    when (val fb = uiState.feedback) {
      is TrashFeedback.Restored -> snackbarHostState.showSnackbar(restoredTemplate.format(fb.count))
      TrashFeedback.Emptied -> snackbarHostState.showSnackbar(emptiedText)
      is TrashFeedback.Message -> snackbarHostState.showSnackbar(fb.text)
      null -> Unit
    }
    if (uiState.feedback != null) {
      viewModel.consumeFeedback()
    }
  }

  val rootLabel =
    remember(rootPath) {
      rootPath.trimEnd('/', '\\').substringAfterLast('/').ifBlank { rootPath }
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
              text = stringResource(R.string.trash_title),
              style = MaterialTheme.typography.titleLarge,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            if (rootLabel.isNotBlank()) {
              Text(
                text = rootLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        },
        navigationIcon = {
          IconButton(
            onClick = onNavigateBack,
            modifier = Modifier.testTag("trash_back_button"),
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
          Button(
            onClick = viewModel::requestEmptyTrash,
            enabled = uiState.totalFiles > 0 && !uiState.isBusy && !uiState.isLoading,
            colors =
              ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
              ),
            modifier =
              Modifier.fillMaxWidth()
                .widthIn(max = 600.dp)
                .heightIn(min = 50.dp)
                .testTag("trash_empty_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.DeleteForever,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = stringResource(R.string.trash_empty_action))
          }
        }
      }
    },
  ) { innerPadding ->
    Box(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      contentAlignment = Alignment.TopCenter,
    ) {
      Column(modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)) {
        if (uiState.isBusy) {
          LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (uiState.isLoading) {
          Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
          }
        } else {
          LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("trash_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            if (uiState.trashFolderPath.isNotBlank()) {
              item(key = "hidden_path_banner") {
                HiddenPathCard(
                  path = uiState.trashFolderPath,
                  onCopy = {
                    val clipboard =
                      context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(
                      ClipData.newPlainText("Trash folder path", uiState.trashFolderPath)
                    )
                    scope.launch { snackbarHostState.showSnackbar(pathCopiedText) }
                  },
                )
              }
            }

            if (uiState.runs.isEmpty()) {
              item(key = "empty_state") {
                Column(
                  modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 24.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.DeleteSweep,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(48.dp),
                  )
                  Text(
                    text = stringResource(R.string.trash_empty_state_title),
                    style = MaterialTheme.typography.titleMedium,
                  )
                  Text(
                    text = stringResource(R.string.trash_empty_state_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                  )
                }
              }
            } else {
              uiState.runs.forEach { run ->
                item(key = "run_header_${run.runId}") {
                  TrashRunHeader(
                    run = run,
                    enabled = !uiState.isBusy,
                    onRestoreAll = { viewModel.restoreAllInRun(run) },
                  )
                }
                items(
                  items = run.items,
                  key = { "${it.runId}_${it.trashedFile}" },
                ) { item ->
                  TrashEntryRow(
                    item = item,
                    errorMessage = uiState.itemErrors[item.trashedFile.toString()],
                    enabled = !uiState.isBusy,
                    onRestore = { viewModel.restoreItem(item) },
                  )
                }
              }
            }
          }
        }
      }
    }
  }

  if (uiState.showEmptyConfirmDialog) {
    val formattedSize = TrashManager.formatBytes(uiState.totalSizeBytes)
    AlertDialog(
      onDismissRequest = viewModel::dismissEmptyTrashDialog,
      icon = {
        Icon(
          imageVector = Icons.Rounded.DeleteForever,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.error,
        )
      },
      title = { Text(text = stringResource(R.string.trash_empty_confirm_title)) },
      text = {
        Text(
          text =
            stringResource(
              R.string.trash_empty_confirm_body,
              uiState.totalFiles,
              formattedSize,
            )
        )
      },
      confirmButton = {
        TextButton(
          onClick = viewModel::confirmEmptyTrash,
          colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
          modifier = Modifier.testTag("trash_empty_confirm_button"),
        ) {
          Text(text = stringResource(R.string.trash_empty_confirm_button))
        }
      },
      dismissButton = {
        TextButton(
          onClick = viewModel::dismissEmptyTrashDialog,
          modifier = Modifier.testTag("trash_empty_cancel_button"),
        ) {
          Text(text = stringResource(R.string.common_cancel))
        }
      },
    )
  }
}

@Composable
private fun HiddenPathCard(
  path: String,
  onCopy: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    modifier = modifier.fillMaxWidth().testTag("trash_hidden_path_card"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = stringResource(R.string.trash_hidden_path_label),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = path,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }
      IconButton(
        onClick = onCopy,
        modifier = Modifier.testTag("trash_copy_path_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.ContentCopy,
          contentDescription = stringResource(R.string.cd_copy_trash_path),
          modifier = Modifier.size(18.dp),
        )
      }
    }
  }
}

@Composable
private fun TrashRunHeader(
  run: TrashRun,
  enabled: Boolean,
  onRestoreAll: () -> Unit,
) {
  val dateFormatter = remember {
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
      .withZone(ZoneId.systemDefault())
  }
  val dateLabel =
    remember(run.createdAt) {
      if (run.createdAt > 0L) dateFormatter.format(Instant.ofEpochMilli(run.createdAt)) else run.runId
    }
  val sizeText = remember(run.totalSizeBytes) { TrashManager.formatBytes(run.totalSizeBytes) }

  Row(
    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Text(
        text = dateLabel,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
      )
      Text(
        text =
          if (run.fileCount == 1) {
            stringResource(R.string.trash_run_meta_single, sizeText)
          } else {
            stringResource(R.string.trash_run_meta, run.fileCount, sizeText)
          },
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    FilledTonalButton(
      onClick = onRestoreAll,
      enabled = enabled,
      modifier = Modifier.heightIn(min = 48.dp).testTag("trash_restore_all_${run.runId}"),
    ) {
      Text(text = stringResource(R.string.trash_restore_all))
    }
  }
}

@Composable
private fun TrashEntryRow(
  item: TrashItem,
  errorMessage: String?,
  enabled: Boolean,
  onRestore: () -> Unit,
) {
  val sizeText = remember(item.sizeBytes) { TrashManager.formatBytes(item.sizeBytes) }

  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    modifier = Modifier.fillMaxWidth().testTag("trash_item_${item.name}"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = item.originalRelativePath,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = "${item.name} • $sizeText",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (!item.reason.isNullOrBlank()) {
          Text(
            text = item.reason,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else if (!item.hasManifest) {
          Text(
            text = stringResource(R.string.trash_missing_manifest_note),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (!errorMessage.isNullOrBlank()) {
          Text(
            text = errorMessage,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
          )
        }
      }

      OutlinedButton(
        onClick = onRestore,
        enabled = enabled,
        modifier = Modifier.heightIn(min = 48.dp).testTag("trash_restore_${item.name}"),
      ) {
        Icon(
          imageVector = Icons.Rounded.RestoreFromTrash,
          contentDescription = null,
          modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(text = stringResource(R.string.trash_restore))
      }
    }
  }
}
