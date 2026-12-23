package com.example.filecommander.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RuleFolder
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.filecommander.data.LastRunSummary
import com.example.filecommander.engine.ExecutionState
import com.example.filecommander.ui.common.formatRelativeAge
import java.util.Locale

@Composable
fun HomeScreen(
  uiState: HomeUiState,
  allFilesGranted: Boolean,
  onRunNow: () -> Unit,
  onCancelRun: () -> Unit,
  onGrantAllFilesAccess: () -> Unit,
  onAllowBatteryOptimization: () -> Unit,
  onDismissBatteryBanner: () -> Unit,
  onOpenRules: () -> Unit,
  onCreateRule: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(
      modifier =
        Modifier.widthIn(max = 600.dp)
          .fillMaxSize()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 20.dp, vertical = 20.dp),
      verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
      // Top Greeting Card with persisted last-run summary
      GreetingCard(
        enabledRuleCount = uiState.enabledRuleCount,
        lastRunSummary = uiState.lastRunSummary,
      )

      // One-time Battery Optimization Banner
      AnimatedVisibility(
        visible = uiState.showBatteryBanner,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
      ) {
        BatteryOptimizationBanner(
          onAllowClick = onAllowBatteryOptimization,
          onDismissClick = onDismissBatteryBanner,
        )
      }

      // Center Hero Action / Live Progress / Result / Error
      val heroKey =
        when {
          !allFilesGranted -> "grant"
          uiState.executionState is ExecutionState.Idle -> "idle"
          uiState.executionState is ExecutionState.Running -> "running"
          uiState.executionState is ExecutionState.Finished -> "finished"
          uiState.executionState is ExecutionState.Error -> "error"
          else -> "idle"
        }

      Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
      ) {
        AnimatedContent(
          targetState = heroKey,
          transitionSpec = {
            fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(160))
          },
          label = "home_hero_state_transition",
        ) { stateKey ->
          when (stateKey) {
            "grant" -> {
              CircularHeroAction(
                label = stringResource(R.string.home_grant_access_cta),
                helperText = stringResource(R.string.home_grant_access_hint),
                accessibilityLabel = stringResource(R.string.cd_grant_access_button),
                icon = Icons.Rounded.FolderOpen,
                enabled = true,
                isWarningStyle = true,
                onClick = onGrantAllFilesAccess,
                testTag = "home_grant_access_button",
              )
            }

            "running" -> {
              val running = uiState.executionState as? ExecutionState.Running
              if (running != null) {
                ProgressCard(state = running, onCancel = onCancelRun)
              }
            }

            "finished" -> {
              val finished = uiState.executionState as? ExecutionState.Finished
              if (finished != null) {
                ResultCard(
                  state = finished,
                  canRunAgain = uiState.enabledRuleCount > 0,
                  onRunAgain = onRunNow,
                )
              }
            }

            "error" -> {
              val error = uiState.executionState as? ExecutionState.Error
              if (error != null) {
                ErrorCard(
                  message = error.message,
                  onRetry = onRunNow,
                )
              }
            }

            else -> {
              if (uiState.isLoadingRules) {
                Box(
                  modifier = Modifier.size(212.dp),
                  contentAlignment = Alignment.Center,
                ) {
                  CircularProgressIndicator()
                }
              } else {
                val canRun = uiState.enabledRuleCount > 0
                val helperText =
                  when {
                    canRun -> null
                    uiState.totalRuleCount > 0 -> stringResource(R.string.home_enable_rule_hint)
                    else -> stringResource(R.string.home_run_disabled_hint)
                  }
                CircularHeroAction(
                  label = stringResource(R.string.home_run_now),
                  helperText = helperText,
                  accessibilityLabel = stringResource(R.string.cd_run_now_button),
                  icon = Icons.Rounded.PlayArrow,
                  enabled = canRun,
                  isWarningStyle = false,
                  onClick = onRunNow,
                  testTag = "home_run_now_button",
                )
              }
            }
          }
        }
      }

      // Quick Actions
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
          text = stringResource(R.string.home_quick_actions),
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onBackground,
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Button(
            onClick = onCreateRule,
            modifier = Modifier.weight(1f).heightIn(min = 50.dp).testTag("home_new_rule_button"),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Add,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = stringResource(R.string.home_new_rule))
          }

          FilledTonalButton(
            onClick = onOpenRules,
            modifier = Modifier.weight(1f).heightIn(min = 50.dp).testTag("home_open_rules_button"),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.RuleFolder,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = stringResource(R.string.home_open_rules))
          }
        }
      }
    }
  }
}

@Composable
private fun GreetingCard(enabledRuleCount: Int, lastRunSummary: LastRunSummary?) {
  Surface(
    modifier = Modifier.fillMaxWidth().testTag("home_greeting_card"),
    shape = RoundedCornerShape(22.dp),
    color = MaterialTheme.colorScheme.surface,
    tonalElevation = 2.dp,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(
      modifier = Modifier.padding(18.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MaterialTheme.colorScheme.primaryContainer,
          modifier = Modifier.size(46.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.Shield,
              contentDescription = stringResource(R.string.cd_app_logo),
              tint = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.size(24.dp),
            )
          }
        }

        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.home_subtitle),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
          )
          Text(
            text = stringResource(R.string.home_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }

        Surface(
          shape = RoundedCornerShape(999.dp),
          color =
            if (enabledRuleCount > 0) {
              MaterialTheme.colorScheme.tertiaryContainer
            } else {
              MaterialTheme.colorScheme.surfaceContainerHighest
            },
        ) {
          Text(
            text =
              if (enabledRuleCount > 0) {
                stringResource(R.string.home_rules_active_count, enabledRuleCount)
              } else {
                stringResource(R.string.home_rules_none_active)
              },
            style = MaterialTheme.typography.labelSmall,
            color =
              if (enabledRuleCount > 0) {
                MaterialTheme.colorScheme.onTertiaryContainer
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant
              },
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
          )
        }
      }

      val summaryText =
        when {
          lastRunSummary == null -> stringResource(R.string.home_last_run_none)
          lastRunSummary.cancelled ->
            stringResource(
              R.string.home_last_run_cancelled_relative,
              lastRunSummary.moved,
              lastRunSummary.total,
              formatRelativeAge(lastRunSummary.finishedAtEpochMillis),
            )
          else ->
            stringResource(
              R.string.home_last_run_done_relative,
              lastRunSummary.moved,
              lastRunSummary.skipped,
              lastRunSummary.failed,
              formatRelativeAge(lastRunSummary.finishedAtEpochMillis),
            )
        }

      Text(
        text = summaryText,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun BatteryOptimizationBanner(onAllowClick: () -> Unit, onDismissClick: () -> Unit) {
  Surface(
    modifier = Modifier.fillMaxWidth().testTag("home_battery_banner"),
    shape = RoundedCornerShape(18.dp),
    color = MaterialTheme.colorScheme.secondaryContainer,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f)),
  ) {
    Row(
      modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Icon(
        imageVector = Icons.Rounded.BatteryChargingFull,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.size(22.dp),
      )

      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = stringResource(R.string.home_battery_title),
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        Text(
          text = stringResource(R.string.home_battery_body),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
        )
      }

      FilledTonalButton(
        onClick = onAllowClick,
        modifier = Modifier.heightIn(min = 48.dp).testTag("home_battery_allow_button"),
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
      ) {
        Text(text = stringResource(R.string.home_battery_allow))
      }

      IconButton(
        onClick = onDismissClick,
        modifier = Modifier.testTag("home_battery_dismiss_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.Close,
          contentDescription = stringResource(R.string.cd_dismiss_banner),
          tint = MaterialTheme.colorScheme.onSecondaryContainer,
          modifier = Modifier.size(20.dp),
        )
      }
    }
  }
}

@Composable
private fun CircularHeroAction(
  label: String,
  helperText: String?,
  accessibilityLabel: String,
  icon: ImageVector,
  enabled: Boolean,
  isWarningStyle: Boolean,
  onClick: () -> Unit,
  testTag: String,
) {
  val ringColor =
    when {
      isWarningStyle -> MaterialTheme.colorScheme.error.copy(alpha = 0.16f)
      enabled -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
      else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
    }

  val containerBrush =
    when {
      isWarningStyle ->
        Brush.linearGradient(
          listOf(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.error.copy(alpha = 0.85f))
        )
      enabled ->
        Brush.linearGradient(
          listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary)
        )
      else ->
        Brush.linearGradient(
          listOf(
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.surfaceContainerHigh,
          )
        )
    }

  val contentColor =
    when {
      isWarningStyle -> MaterialTheme.colorScheme.onError
      enabled -> MaterialTheme.colorScheme.onPrimary
      else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // Soft outer halo ring around the 180dp circular button
    Box(
      modifier = Modifier.size(212.dp).clip(CircleShape).background(ringColor),
      contentAlignment = Alignment.Center,
    ) {
      Box(
        modifier =
          Modifier.size(180.dp)
            .clip(CircleShape)
            .background(containerBrush)
            .semantics { contentDescription = accessibilityLabel }
            .clickable(
              enabled = enabled,
              role = Role.Button,
              interactionSource = remember { MutableInteractionSource() },
              indication = ripple(bounded = true, color = Color.White),
              onClick = onClick,
            )
            .testTag(testTag),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier.size(56.dp),
          )
          Text(
            text = label,
            style = MaterialTheme.typography.titleLarge,
            color = contentColor,
            textAlign = TextAlign.Center,
          )
        }
      }
    }

    if (helperText != null) {
      Text(
        text = helperText,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.widthIn(max = 320.dp),
      )
    }
  }
}

@Composable
private fun ProgressCard(state: ExecutionState.Running, onCancel: () -> Unit) {
  val remaining = (state.total - state.completed).coerceAtLeast(0)

  Surface(
    modifier = Modifier.fillMaxWidth().testTag("home_progress_card"),
    shape = RoundedCornerShape(24.dp),
    color = MaterialTheme.colorScheme.surface,
    tonalElevation = 3.dp,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
  ) {
    Column(
      modifier = Modifier.padding(22.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        CircularProgressIndicator(
          modifier = Modifier.size(22.dp),
          strokeWidth = 2.5.dp,
          color = MaterialTheme.colorScheme.primary,
        )
        Text(
          text = stringResource(R.string.home_moving_title),
          style = MaterialTheme.typography.titleLarge,
          color = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.weight(1f),
        )
        if (state.total > 0) {
          Text(
            text = "${state.completed}/${state.total}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }

      if (state.total > 0) {
        LinearProgressIndicator(
          progress = { (state.completed.toFloat() / state.total.toFloat()).coerceIn(0f, 1f) },
          modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(999.dp)),
        )
      } else {
        LinearProgressIndicator(
          modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(999.dp))
        )
      }

      Text(
        text = stringResource(R.string.home_moving_file, ellipsizeMiddle(state.currentFile)),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        StatChip(
          text = stringResource(R.string.home_stat_moved, state.moved),
          modifier = Modifier.weight(1f),
        )
        StatChip(
          text = stringResource(R.string.home_stat_skipped, state.skipped),
          modifier = Modifier.weight(1f),
        )
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        StatChip(
          text = stringResource(R.string.home_stat_failed, state.failed),
          isError = state.failed > 0,
          modifier = Modifier.weight(1f),
        )
        StatChip(
          text = stringResource(R.string.home_stat_remaining, remaining),
          modifier = Modifier.weight(1f),
        )
      }

      val cancelDescription = stringResource(R.string.cd_cancel_run_button)
      OutlinedButton(
        onClick = onCancel,
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics { contentDescription = cancelDescription }
            .testTag("home_cancel_button"),
        shape = RoundedCornerShape(12.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.Stop,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = stringResource(R.string.home_cancel))
      }
    }
  }
}

@Composable
private fun ResultCard(
  state: ExecutionState.Finished,
  canRunAgain: Boolean,
  onRunAgain: () -> Unit,
) {
  val durationText = formatDurationSeconds(state.durationMs)
  val isCancelled = state.cancelled
  val accentColor =
    when {
      isCancelled -> MaterialTheme.colorScheme.secondary
      state.failed > 0 -> MaterialTheme.colorScheme.error
      else -> MaterialTheme.colorScheme.tertiary
    }
  val containerColor =
    when {
      isCancelled -> MaterialTheme.colorScheme.secondaryContainer
      state.failed > 0 -> MaterialTheme.colorScheme.errorContainer
      else -> MaterialTheme.colorScheme.tertiaryContainer
    }
  val onContainerColor =
    when {
      isCancelled -> MaterialTheme.colorScheme.onSecondaryContainer
      state.failed > 0 -> MaterialTheme.colorScheme.onErrorContainer
      else -> MaterialTheme.colorScheme.onTertiaryContainer
    }

  Surface(
    modifier = Modifier.fillMaxWidth().testTag("home_result_card"),
    shape = RoundedCornerShape(24.dp),
    color = MaterialTheme.colorScheme.surface,
    tonalElevation = 2.dp,
    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
  ) {
    Column(
      modifier = Modifier.padding(22.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Surface(shape = CircleShape, color = containerColor, modifier = Modifier.size(56.dp)) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector =
              if (isCancelled) Icons.Rounded.PauseCircle else Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = onContainerColor,
            modifier = Modifier.size(28.dp),
          )
        }
      }

      Text(
        text =
          if (isCancelled) {
            stringResource(R.string.home_result_title_cancelled)
          } else {
            stringResource(R.string.home_result_title_done)
          },
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
      )

      Text(
        text =
          if (isCancelled) {
            stringResource(
              R.string.home_result_summary_cancelled,
              state.moved,
              state.total,
              state.skipped,
              state.failed,
              durationText,
            )
          } else {
            stringResource(
              R.string.home_result_summary_done,
              state.moved,
              state.skipped,
              state.failed,
              durationText,
            )
          },
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )

      if (state.foldersDeleted > 0) {
        Text(
          text = stringResource(R.string.folders_removed_count, state.foldersDeleted),
          style = MaterialTheme.typography.labelLarge,
          color = onContainerColor,
          modifier = Modifier.testTag("home_result_folders_removed"),
        )
      }

      var showFailedFiles by remember(state.finishedAtEpochMillis) { mutableStateOf(false) }

      if (state.failed > 0) {
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(14.dp),
          color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
        ) {
          Column(modifier = Modifier.fillMaxWidth()) {
            TextButton(
              onClick = { showFailedFiles = !showFailedFiles },
              modifier =
                Modifier.fillMaxWidth()
                  .heightIn(min = 48.dp)
                  .testTag("home_failed_files_toggle"),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = stringResource(R.string.home_failed_files_header, state.failed),
                  style = MaterialTheme.typography.titleSmall,
                  color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Icon(
                  imageVector =
                    if (showFailedFiles) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onErrorContainer,
                )
              }
            }

            AnimatedVisibility(visible = showFailedFiles) {
              Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                if (state.failedFiles.isEmpty()) {
                  Text(
                    text = stringResource(R.string.home_failed_files_empty_detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                  )
                } else {
                  state.failedFiles.forEachIndexed { idx, detail ->
                    if (idx > 0) {
                      HorizontalDivider(
                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.15f)
                      )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                      Text(
                        text = detail.path,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                      )
                      Text(
                        text = detail.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }

      Button(
        onClick = onRunAgain,
        enabled = canRunAgain,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("home_run_again_button"),
        shape = RoundedCornerShape(12.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.PlayArrow,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = stringResource(R.string.home_run_again))
      }
    }
  }
}

@Composable
private fun ErrorCard(message: String, onRetry: () -> Unit) {
  Surface(
    modifier = Modifier.fillMaxWidth().testTag("home_error_card"),
    shape = RoundedCornerShape(24.dp),
    color = MaterialTheme.colorScheme.errorContainer,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
  ) {
    Column(
      modifier = Modifier.padding(22.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Icon(
        imageVector = Icons.Rounded.ErrorOutline,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.size(36.dp),
      )
      Text(
        text = stringResource(R.string.home_error_title),
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onErrorContainer,
      )
      Text(
        text = message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onErrorContainer,
        textAlign = TextAlign.Center,
      )
      Button(
        onClick = onRetry,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("home_retry_button"),
        shape = RoundedCornerShape(12.dp),
        colors =
          ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
          ),
      ) {
        Icon(
          imageVector = Icons.Rounded.Refresh,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = stringResource(R.string.home_retry))
      }
    }
  }
}

@Composable
private fun StatChip(text: String, modifier: Modifier = Modifier, isError: Boolean = false) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(10.dp),
    color =
      if (isError) {
        MaterialTheme.colorScheme.errorContainer
      } else {
        MaterialTheme.colorScheme.surfaceContainer
      },
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelSmall,
      color =
        if (isError) {
          MaterialTheme.colorScheme.onErrorContainer
        } else {
          MaterialTheme.colorScheme.onSurface
        },
      textAlign = TextAlign.Center,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
    )
  }
}

private fun ellipsizeMiddle(text: String, maxChars: Int = 38): String {
  if (text.length <= maxChars) return text
  val keepStart = (maxChars - 1) / 2
  val keepEnd = maxChars - 1 - keepStart
  return text.take(keepStart) + "…" + text.takeLast(keepEnd)
}

private fun formatDurationSeconds(durationMs: Long): String {
  val seconds = durationMs / 1000.0
  return if (seconds < 10.0) {
    String.format(Locale.US, "%.1fs", seconds)
  } else {
    String.format(Locale.US, "%.0fs", seconds)
  }
}
