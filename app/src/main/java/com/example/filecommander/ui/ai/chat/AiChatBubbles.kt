package com.example.filecommander.ui.ai.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.filecommander.ai.AiMode
import com.example.filecommander.ui.theme.DarkSuccess
import com.example.filecommander.ui.theme.DarkSuccessContainer
import com.example.filecommander.ui.theme.LightSuccess
import com.example.filecommander.ui.theme.LightSuccessContainer
import com.example.filecommander.util.PathTokens
import java.nio.file.Paths

private val UserBubbleShape =
  RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 6.dp)
private val AiBubbleShape =
  RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 6.dp, bottomEnd = 18.dp)

@Composable
internal fun AiEmptyHero(
  mode: AiMode = AiMode.PLAN,
  modifier: Modifier = Modifier,
) {
  if (mode == AiMode.CHAT) {
    Column(
      modifier = modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f),
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.size(64.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.Rounded.ChatBubbleOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(30.dp),
          )
        }
      }
      Spacer(modifier = Modifier.height(16.dp))
      Text(
        text = stringResource(R.string.ai_chat_mode_empty_hint),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.widthIn(max = 300.dp).testTag("ai_chat_mode_empty_hint"),
      )
    }
    return
  }

  Column(
    modifier = modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Surface(
      shape = CircleShape,
      color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
      tonalElevation = 2.dp,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
      modifier = Modifier.size(72.dp),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(
          imageVector = Icons.Rounded.AutoAwesome,
          contentDescription = stringResource(R.string.cd_app_logo),
          tint = MaterialTheme.colorScheme.onPrimaryContainer,
          modifier = Modifier.size(34.dp),
        )
      }
    }
    Spacer(modifier = Modifier.height(20.dp))
    Text(
      text = stringResource(R.string.ai_chat_empty_title),
      style = MaterialTheme.typography.headlineSmall,
      fontWeight = FontWeight.SemiBold,
      color = MaterialTheme.colorScheme.onBackground,
      textAlign = TextAlign.Center,
    )
    Spacer(modifier = Modifier.height(8.dp))
    Text(
      text = stringResource(R.string.ai_chat_empty_subtitle),
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
      modifier = Modifier.widthIn(max = 320.dp),
    )
  }
}

@Composable
internal fun ChatMessageItem(
  message: ChatMessage,
  isReviewEnabled: Boolean,
  onReviewPlan: (String) -> Unit,
  onDiscard: (String) -> Unit,
  onRetry: (String) -> Unit,
  onOpenSettings: () -> Unit,
  onCreatePlan: (String) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  when (message) {
    is ChatMessage.User -> UserBubble(message = message, modifier = modifier)
    is ChatMessage.AiProgress -> AiProgressBubble(message = message, modifier = modifier)
    is ChatMessage.AiPlan ->
      AiPlanBubble(
        message = message,
        reviewEnabled = isReviewEnabled,
        onReview = { onReviewPlan(message.id) },
        onDiscard = { onDiscard(message.id) },
        modifier = modifier,
      )
    is ChatMessage.AiText ->
      AiTextBubble(
        message = message,
        onCreatePlan = onCreatePlan,
        modifier = modifier,
      )
    is ChatMessage.AiInfo -> AiInfoBubble(message = message, modifier = modifier)
    is ChatMessage.AiError ->
      AiErrorBubble(
        message = message,
        onRetry = { onRetry(message.id) },
        onOpenSettings = onOpenSettings,
        modifier = modifier,
      )
  }
}

@Composable
private fun AiTextBubble(
  message: ChatMessage.AiText,
  onCreatePlan: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val lines = remember(message.text) { message.text.lines() }
  BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
    val maxBubbleWidth = maxWidth * 0.85f
    Column(
      horizontalAlignment = Alignment.Start,
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Surface(
        shape = AiBubbleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.widthIn(max = maxBubbleWidth).testTag("chat_bubble_ai_text"),
      ) {
        Column(
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          lines.forEach { rawLine ->
            val trimmed = rawLine.trim()
            when {
              trimmed.isEmpty() -> Spacer(modifier = Modifier.height(4.dp))
              trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") -> {
                val body = trimmed.substring(2).trim()
                Row(
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                  verticalAlignment = Alignment.Top,
                ) {
                  Text(
                    text = "•",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                  )
                  Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                }
              }
              else -> {
                Text(
                  text = rawLine,
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }
            }
          }
        }
      }

      val suggestion = message.planSuggestion?.takeIf { it.isNotBlank() }
      if (suggestion != null) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.widthIn(max = maxBubbleWidth),
        ) {
          OutlinedButton(
            onClick = { onCreatePlan(suggestion) },
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            modifier = Modifier.heightIn(min = 48.dp).testTag("chat_create_plan_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.AutoAwesome,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = stringResource(R.string.ai_chat_create_plan),
              style = MaterialTheme.typography.labelLarge,
              maxLines = 1,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun UserBubble(
  message: ChatMessage.User,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.End,
  ) {
    Surface(
      shape = UserBubbleShape,
      color = MaterialTheme.colorScheme.primaryContainer,
      contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
      tonalElevation = 1.dp,
      modifier = Modifier.widthIn(max = 300.dp).testTag("chat_bubble_user"),
    ) {
      Text(
        text = message.text,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
      )
    }
  }
}

@Composable
private fun AiProgressBubble(
  message: ChatMessage.AiProgress,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.Start,
  ) {
    Surface(
      shape = AiBubbleShape,
      color = MaterialTheme.colorScheme.surfaceVariant,
      contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.widthIn(max = 320.dp).testTag("chat_bubble_progress"),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        CircularProgressIndicator(
          modifier = Modifier.size(16.dp),
          strokeWidth = 2.dp,
          color = MaterialTheme.colorScheme.primary,
        )
        Text(
          text = message.text,
          style = MaterialTheme.typography.bodyMedium,
        )
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiPlanBubble(
  message: ChatMessage.AiPlan,
  reviewEnabled: Boolean,
  onReview: () -> Unit,
  onDiscard: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.Start,
  ) {
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = MaterialTheme.colorScheme.surfaceContainerLow,
      contentColor = MaterialTheme.colorScheme.onSurface,
      tonalElevation = 2.dp,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
      modifier = Modifier.fillMaxWidth(0.92f).testTag("chat_bubble_plan"),
    ) {
      Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.size(28.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(16.dp),
              )
            }
          }
          Text(
            text = stringResource(R.string.ai_chat_plan_ready),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
        }

        Text(
          text = message.summary,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          PlanCountBadge(text = stringResource(R.string.ai_chat_count_move, message.moveCount))
          PlanCountBadge(text = stringResource(R.string.ai_chat_count_rename, message.renameCount))
          PlanCountBadge(text = stringResource(R.string.ai_chat_count_trash, message.trashCount))
          PlanCountBadge(
            text = stringResource(R.string.ai_chat_count_unrecognized, message.unrecognizedCount)
          )
          PlanCountBadge(
            text = stringResource(R.string.ai_chat_count_folders, message.folderCount)
          )
          if (message.rulesApplied.isNotEmpty()) {
            Surface(
              shape = RoundedCornerShape(999.dp),
              color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
              contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.testTag("chat_plan_rules_chip"),
            ) {
              Text(
                text =
                  stringResource(
                    R.string.ai_chat_rules_applied,
                    message.rulesApplied.joinToString(", "),
                  ),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
              )
            }
          }
        }

        if (message.folderCaptions.isNotEmpty()) {
          var tagsExpanded by remember(message.id) { mutableStateOf(false) }
          val rootPath = remember(message.root) { runCatching { Paths.get(message.root) }.getOrNull() }
          Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            TextButton(
              onClick = { tagsExpanded = !tagsExpanded },
              contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
              modifier = Modifier.heightIn(min = 48.dp).testTag("chat_plan_tags_toggle"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Tag,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
              )
              Spacer(modifier = Modifier.width(4.dp))
              Text(
                text =
                  if (tagsExpanded) {
                    stringResource(R.string.ai_chat_tags_toggle_hide)
                  } else {
                    stringResource(R.string.ai_chat_tags_toggle_show, message.folderCaptions.size)
                  },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Spacer(modifier = Modifier.width(2.dp))
              Icon(
                imageVector =
                  if (tagsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
              )
            }
            AnimatedVisibility(visible = tagsExpanded) {
              Column(
                modifier = Modifier.fillMaxWidth().padding(start = 6.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
              ) {
                message.folderCaptions.entries.forEach { (folder, caption) ->
                  val displayFolder =
                    rootPath?.let { PathTokens.displayDestination(folder, it) } ?: folder
                  Text(
                    text = "$displayFolder — $caption",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
            }
          }
        }

        when (message.status) {
          PlanBubbleStatus.PENDING -> {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Button(
                onClick = onReview,
                enabled = reviewEnabled,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                modifier = Modifier.heightIn(min = 48.dp).testTag("chat_plan_review_button"),
              ) {
                Text(text = stringResource(R.string.ai_chat_review_apply))
              }
              TextButton(
                onClick = onDiscard,
                modifier = Modifier.heightIn(min = 48.dp).testTag("chat_plan_discard_button"),
              ) {
                Text(text = stringResource(R.string.ai_chat_discard))
              }
            }
          }
          PlanBubbleStatus.APPLYING -> {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              modifier = Modifier.padding(top = 4.dp).testTag("chat_plan_applying_status"),
            ) {
              CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary,
              )
              Text(
                text = stringResource(R.string.ai_chat_applying_plan),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          PlanBubbleStatus.APPLIED -> {
            PlanAppliedStatusChip(summary = message.appliedSummary)
          }
        }
      }
    }
  }
}

@Composable
private fun PlanAppliedStatusChip(
  summary: String?,
  modifier: Modifier = Modifier,
) {
  val isFailure = summary?.startsWith("Failed:", ignoreCase = true) == true
  val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
  val containerColor =
    when {
      isFailure -> MaterialTheme.colorScheme.errorContainer
      isDark -> DarkSuccessContainer
      else -> LightSuccessContainer
    }
  val contentColor =
    when {
      isFailure -> MaterialTheme.colorScheme.onErrorContainer
      isDark -> DarkSuccess
      else -> LightSuccess
    }
  val label =
    when {
      isFailure && !summary.isNullOrBlank() -> summary
      !summary.isNullOrBlank() -> stringResource(R.string.ai_chat_applied_with_summary, summary)
      else -> stringResource(R.string.ai_chat_applied)
    }

  Surface(
    shape = RoundedCornerShape(12.dp),
    color = containerColor,
    contentColor = contentColor,
    modifier = modifier.padding(top = 4.dp).testTag("chat_plan_applied_status"),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(
        imageVector = if (isFailure) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
        contentDescription = null,
        tint = contentColor,
        modifier = Modifier.size(18.dp),
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        color = contentColor,
      )
    }
  }
}

@Composable
private fun PlanCountBadge(
  text: String,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(999.dp),
    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    modifier = modifier,
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelMedium,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
    )
  }
}

@Composable
private fun AiInfoBubble(
  message: ChatMessage.AiInfo,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.Start,
  ) {
    Surface(
      shape = AiBubbleShape,
      color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
      contentColor = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.widthIn(max = 320.dp).testTag("chat_bubble_info"),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.Info,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.padding(top = 2.dp).size(16.dp),
        )
        Text(
          text = message.text,
          style = MaterialTheme.typography.bodyMedium,
        )
      }
    }
  }
}

@Composable
private fun AiErrorBubble(
  message: ChatMessage.AiError,
  onRetry: () -> Unit,
  onOpenSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.Start,
  ) {
    Surface(
      shape = AiBubbleShape,
      color = MaterialTheme.colorScheme.errorContainer,
      contentColor = MaterialTheme.colorScheme.onErrorContainer,
      modifier = Modifier.widthIn(max = 320.dp).testTag("chat_bubble_error"),
    ) {
      Column(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Row(
          verticalAlignment = Alignment.Top,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(top = 2.dp).size(18.dp),
          )
          Text(
            text = message.text,
            style = MaterialTheme.typography.bodyMedium,
          )
        }
        if (message.retryable || message.openSettings) {
          Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (message.retryable) {
              TextButton(
                onClick = onRetry,
                modifier = Modifier.heightIn(min = 48.dp).testTag("chat_error_retry_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Refresh,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = stringResource(R.string.ai_chat_retry),
                  color = MaterialTheme.colorScheme.onErrorContainer,
                )
              }
            }
            if (message.openSettings) {
              TextButton(
                onClick = onOpenSettings,
                modifier = Modifier.heightIn(min = 48.dp).testTag("chat_error_settings_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Settings,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = stringResource(R.string.ai_chat_open_settings),
                  color = MaterialTheme.colorScheme.onErrorContainer,
                )
              }
            }
          }
        }
      }
    }
  }
}
