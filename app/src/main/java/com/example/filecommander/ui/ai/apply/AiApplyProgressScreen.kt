package com.example.filecommander.ui.ai.apply

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.filecommander.service.AiApplyState
import com.example.filecommander.service.AiApplyTracker
import com.example.filecommander.service.FileManagementService
import com.example.filecommander.ui.theme.DarkSuccess
import com.example.filecommander.ui.theme.DarkSuccessContainer
import com.example.filecommander.ui.theme.LightSuccess
import com.example.filecommander.ui.theme.LightSuccessContainer
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiApplyProgressScreen(
  onDone: () -> Unit,
  onOpenTrash: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val applyState by AiApplyTracker.state.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }

  BackHandler(enabled = applyState is AiApplyState.Running) {
    // Keep user on progress screen while running; explicit Cancel button stops the job cleanly.
  }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = MaterialTheme.colorScheme.background,
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    topBar = {
      TopAppBar(
        title = {
          Text(
            text = stringResource(R.string.apply_screen_title),
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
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
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      contentAlignment = Alignment.TopCenter,
    ) {
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .widthIn(max = 600.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        when (val state = applyState) {
          AiApplyState.Idle -> {
            Surface(
              shape = MaterialTheme.shapes.large,
              color = MaterialTheme.colorScheme.surfaceContainerLow,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                Text(
                  text = stringResource(R.string.apply_idle_message),
                  style = MaterialTheme.typography.bodyLarge,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                  onClick = onDone,
                  modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("apply_done_button"),
                ) {
                  Text(text = stringResource(R.string.apply_done))
                }
              }
            }
          }

          is AiApplyState.Running -> {
            RunningApplyContent(
              state = state,
              onCancel = { FileManagementService.cancelAiApply(context, state.runId) },
            )
          }

          is AiApplyState.Finished -> {
            FinishedApplyContent(
              state = state,
              onOpenTrash = onOpenTrash,
              onDone = onDone,
            )
          }

          is AiApplyState.Error -> {
            Surface(
              shape = MaterialTheme.shapes.large,
              color = MaterialTheme.colorScheme.errorContainer,
              modifier = Modifier.fillMaxWidth().testTag("apply_error_card"),
            ) {
              Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                  )
                  Text(
                    text = stringResource(R.string.apply_error_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                  )
                }
                Text(
                  text = state.message,
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Button(
                  onClick = onDone,
                  modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("apply_done_button"),
                ) {
                  Text(text = stringResource(R.string.apply_done))
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun RunningApplyContent(
  state: AiApplyState.Running,
  onCancel: () -> Unit,
) {
  Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    modifier = Modifier.fillMaxWidth().testTag("apply_running_card"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.apply_screen_running),
            style = MaterialTheme.typography.titleMedium,
          )
          Text(
            text = stringResource(R.string.apply_screen_progress_count, state.done, state.total),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      val fraction =
        if (state.total > 0) (state.done.toFloat() / state.total.toFloat()).coerceIn(0f, 1f) else 0f
      LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())

      if (state.currentFile.isNotBlank()) {
        Text(
          text = state.currentFile,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }

      StatsGrid(
        moved = state.moved,
        renamed = state.renamed,
        trashed = state.trashed,
        skipped = state.skipped,
        failed = state.failed,
        foldersDeleted = state.foldersDeleted,
      )

      OutlinedButton(
        onClick = onCancel,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("apply_cancel_button"),
      ) {
        Text(text = stringResource(R.string.common_cancel))
      }
    }
  }
}

@Composable
private fun FinishedApplyContent(
  state: AiApplyState.Finished,
  onOpenTrash: () -> Unit,
  onDone: () -> Unit,
) {
  val summary = state.summary
  var showFailures by remember { mutableStateOf(false) }
  val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

  Surface(
    shape = MaterialTheme.shapes.large,
    color =
      if (summary.cancelled) {
        MaterialTheme.colorScheme.surfaceContainerHigh
      } else if (isDark) {
        DarkSuccessContainer
      } else {
        LightSuccessContainer
      },
    modifier = Modifier.fillMaxWidth().testTag("apply_finished_card"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Icon(
          imageVector =
            if (summary.cancelled) Icons.Rounded.Close else Icons.Rounded.CheckCircle,
          contentDescription = null,
          tint =
            if (summary.cancelled) {
              MaterialTheme.colorScheme.onSurfaceVariant
            } else if (isDark) {
              DarkSuccess
            } else {
              LightSuccess
            },
          modifier = Modifier.size(28.dp),
        )
        Text(
          text =
            stringResource(
              if (summary.cancelled) R.string.apply_screen_cancelled else R.string.apply_screen_complete
            ),
          style = MaterialTheme.typography.titleLarge,
        )
      }

      Text(
        text =
          stringResource(
            R.string.notification_ai_apply_summary,
            summary.moved,
            summary.renamed,
            summary.trashed,
            summary.failed,
          ),
        style = MaterialTheme.typography.bodyMedium,
      )

      StatsGrid(
        moved = summary.moved,
        renamed = summary.renamed,
        trashed = summary.trashed,
        skipped = summary.skipped,
        failed = summary.failed,
        foldersDeleted = summary.foldersDeleted,
      )

      if (summary.failures.isNotEmpty()) {
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.fillMaxWidth()) {
            Row(
              modifier =
                Modifier.fillMaxWidth()
                  .heightIn(min = 48.dp)
                  .clickable { showFailures = !showFailures }
                  .padding(horizontal = 12.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = stringResource(R.string.apply_failures_header, summary.failures.size),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
              )
              Icon(
                imageVector = if (showFailures) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
              )
            }
            AnimatedVisibility(visible = showFailures) {
              Column(
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                summary.failures.forEach { (path, reason) ->
                  Text(
                    text = "${path.fileName ?: path} — $reason",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                  )
                }
              }
            }
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedButton(
          onClick = onOpenTrash,
          modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("apply_open_trash_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.DeleteOutline,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(text = stringResource(R.string.apply_open_trash), maxLines = 1)
        }
        Button(
          onClick = onDone,
          modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("apply_done_button"),
        ) {
          Text(text = stringResource(R.string.apply_done))
        }
      }
    }
  }
}

@Composable
private fun StatsGrid(
  moved: Int,
  renamed: Int,
  trashed: Int,
  skipped: Int,
  failed: Int,
  foldersDeleted: Int,
) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      StatPill(label = stringResource(R.string.apply_stat_moved), value = moved, modifier = Modifier.weight(1f))
      StatPill(label = stringResource(R.string.apply_stat_renamed), value = renamed, modifier = Modifier.weight(1f))
      StatPill(label = stringResource(R.string.apply_stat_trashed), value = trashed, modifier = Modifier.weight(1f))
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      StatPill(label = stringResource(R.string.apply_stat_skipped), value = skipped, modifier = Modifier.weight(1f))
      StatPill(label = stringResource(R.string.apply_stat_failed), value = failed, modifier = Modifier.weight(1f))
      StatPill(label = stringResource(R.string.apply_stat_folders), value = foldersDeleted, modifier = Modifier.weight(1f))
    }
  }
}

@Composable
private fun StatPill(label: String, value: Int, modifier: Modifier = Modifier) {
  Surface(
    shape = MaterialTheme.shapes.small,
    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
    modifier = modifier,
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(
        text = value.toString(),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}
