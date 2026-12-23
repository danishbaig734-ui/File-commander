package com.example.filecommander.ui.ai.chat

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.filecommander.ai.AiMode
import com.example.filecommander.ai.trash.TrashManager
import com.example.filecommander.ui.ai.AiSettingsActionIcon
import com.example.filecommander.ui.common.FolderPickerDialog
import java.io.File
import kotlinx.coroutines.launch

/**
 * Chat-style AI Organize screen with a subtle animated idle gradient that switches cleanly to a
 * solid background as soon as the user begins typing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiChatScreen(
  onOpenSettings: () -> Unit,
  onOpenTrash: () -> Unit,
  onNavigateToReview: () -> Unit,
  consumeReviewOutcome: () -> Boolean? = { null },
  modifier: Modifier = Modifier,
  viewModel: AiChatViewModel = viewModel(factory = AiChatViewModel.Factory),
) {
  val mode by viewModel.mode.collectAsStateWithLifecycle()
  val messages by viewModel.messages.collectAsStateWithLifecycle()
  val input by viewModel.input.collectAsStateWithLifecycle()
  val isPlanning by viewModel.isPlanning.collectAsStateWithLifecycle()
  val isChatResponding by viewModel.isChatResponding.collectAsStateWithLifecycle()
  val isApplying by viewModel.isApplying.collectAsStateWithLifecycle()
  val selectedFolder by viewModel.selectedFolder.collectAsStateWithLifecycle()
  val recursive by viewModel.recursive.collectAsStateWithLifecycle()
  val chatContext by viewModel.chatContext.collectAsStateWithLifecycle()
  val trashSummary by viewModel.trashSummary.collectAsStateWithLifecycle()
  val lifecycleOwner = LocalLifecycleOwner.current
  val isBusy = if (mode == AiMode.PLAN) isPlanning else isChatResponding

  val isIdle = input.isEmpty()
  val backgroundColor = MaterialTheme.colorScheme.background
  val isDark = AiChatColors.isDarkSurface(backgroundColor)
  val (c0, c1, c2) = remember(isDark) { AiChatColors.gradientStops(isDark) }

  // Infinite shift animation read strictly inside drawBehind when isIdle is true.
  val infiniteTransition = rememberInfiniteTransition(label = "ai_bg")
  val shiftState =
    infiniteTransition.animateFloat(
      initialValue = 0f,
      targetValue = 1f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 6000, easing = LinearEasing),
          repeatMode = RepeatMode.Reverse,
        ),
      label = "ai_bg_shift",
    )

  var showFolderPicker by remember { mutableStateOf(false) }
  val snackbarHostState = remember { SnackbarHostState() }
  val listState = rememberLazyListState()
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val voicePrompt = stringResource(R.string.ai_chat_voice_prompt)
  val voiceUnavailableMsg = stringResource(R.string.ai_chat_voice_unavailable)
  val voiceNoSpeechMsg = stringResource(R.string.ai_chat_voice_no_speech)

  val speechLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
      when (result.resultCode) {
        Activity.RESULT_OK -> {
          val spoken =
            result.data
              ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
              ?.firstOrNull()
              ?.trim()
          if (!spoken.isNullOrBlank()) {
            viewModel.onInputChanged(spoken)
          } else {
            scope.launch { snackbarHostState.showSnackbar(voiceNoSpeechMsg) }
          }
        }
        Activity.RESULT_CANCELED -> Unit
        else -> Unit
      }
    }

  val launchVoiceInput: () -> Unit = {
    val intent =
      Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(
          RecognizerIntent.EXTRA_LANGUAGE_MODEL,
          RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
        )
        putExtra(RecognizerIntent.EXTRA_PROMPT, voicePrompt)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
      }
    if (intent.resolveActivity(context.packageManager) == null) {
      scope.launch { snackbarHostState.showSnackbar(voiceUnavailableMsg) }
    } else {
      try {
        speechLauncher.launch(intent)
      } catch (_: ActivityNotFoundException) {
        scope.launch { snackbarHostState.showSnackbar(voiceUnavailableMsg) }
      }
    }
  }

  DisposableEffect(lifecycleOwner, viewModel, consumeReviewOutcome) {
    viewModel.refreshTrashSummary()
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        viewModel.refreshTrashSummary()
        when (consumeReviewOutcome()) {
          true -> viewModel.markApplyConfirmed()
          false -> viewModel.onReviewDismissedWithoutApply()
          null -> Unit
        }
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  LaunchedEffect(viewModel) {
    viewModel.events.collect { event ->
      when (event) {
        AiChatEvent.OpenFolderPicker -> showFolderPicker = true
        AiChatEvent.OpenSettings -> onOpenSettings()
        AiChatEvent.OpenReview -> onNavigateToReview()
      }
    }
  }

  val lastMessageKey =
    messages.lastOrNull()?.let { msg ->
      when (msg) {
        is ChatMessage.AiProgress -> "${msg.id}:${msg.text}"
        is ChatMessage.AiPlan -> "${msg.id}:${msg.status}:${msg.appliedSummary.orEmpty()}"
        else -> msg.id
      }
    }
  LaunchedEffect(messages.size, lastMessageKey) {
    if (messages.isNotEmpty()) {
      listState.animateScrollToItem(messages.lastIndex)
    }
  }

  val handleOpenTrash: () -> Unit = onOpenTrash

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .drawBehind {
          if (isIdle) {
            val shift = shiftState.value
            val offsetX = shift * size.width * 0.45f
            val brush =
              Brush.linearGradient(
                colorStops = arrayOf(0f to c0, 0.5f to c1, 1f to c2),
                start = Offset(offsetX - size.width * 0.15f, 0f),
                end = Offset(offsetX + size.width * 0.85f, size.height),
              )
            drawRect(brush = brush)
          } else {
            drawRect(color = backgroundColor)
          }
        },
  ) {
    Scaffold(
      modifier = Modifier.fillMaxSize(),
      containerColor = Color.Transparent,
      contentWindowInsets = WindowInsets(0, 0, 0, 0),
      snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
      topBar = {
        Column(modifier = Modifier.fillMaxWidth().systemBarsPadding()) {
          TopAppBar(
            title = {
              Text(
                text = stringResource(R.string.ai_organize_title),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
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
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
          )

          ContextChipBar(
            selectedFolder = selectedFolder,
            recursive = recursive,
            onChooseFolder = { showFolderPicker = true },
            onRecursiveChanged = viewModel::onRecursiveChanged,
          )

          if (mode == AiMode.CHAT) {
            ChatContextStatusRow(
              chatContext = chatContext,
              onRefresh = { viewModel.resetChatContext() },
              modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
          }

          AiModeToggleBar(
            mode = mode,
            onModeSelected = viewModel::setMode,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
          )

          if (trashSummary.fileCount > 0) {
            val sizeText =
              remember(trashSummary.totalSizeBytes) {
                TrashManager.formatBytes(trashSummary.totalSizeBytes)
              }
            val summaryText =
              if (trashSummary.fileCount == 1) {
                stringResource(R.string.trash_summary_single, sizeText)
              } else {
                stringResource(R.string.trash_summary_banner, trashSummary.fileCount, sizeText)
              }
            Surface(
              onClick = handleOpenTrash,
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
              modifier =
                Modifier.fillMaxWidth()
                  .padding(horizontal = 16.dp, vertical = 4.dp)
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
      },
    ) { innerPadding ->
      Column(
        modifier =
          Modifier.fillMaxSize()
            .padding(innerPadding)
            .navigationBarsPadding()
            .imePadding(),
      ) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
          if (messages.isEmpty()) {
            AiEmptyHero(mode = mode, modifier = Modifier.align(Alignment.Center))
          } else {
            val isReviewEnabled = !isPlanning && !isApplying
            LazyColumn(
              state = listState,
              modifier = Modifier.fillMaxSize().testTag("ai_chat_messages"),
              contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              items(items = messages, key = { it.id }) { msg ->
                ChatMessageItem(
                  message = msg,
                  isReviewEnabled = isReviewEnabled,
                  onReviewPlan = viewModel::openPlanReview,
                  onDiscard = viewModel::discardMessage,
                  onRetry = viewModel::retry,
                  onOpenSettings = viewModel::openSettings,
                  onCreatePlan = viewModel::handoffToPlan,
                )
              }
            }
          }
        }

        ChatInputBar(
          mode = mode,
          value = input,
          isBusy = isBusy,
          onValueChange = viewModel::onInputChanged,
          onVoiceClick = launchVoiceInput,
          onSend = {
            if (mode == AiMode.CHAT) {
              viewModel.sendChatPrompt()
            } else {
              viewModel.sendPrompt()
            }
          },
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        )
      }
    }
  }

  if (showFolderPicker) {
    FolderPickerDialog(
      title = stringResource(R.string.ai_chat_choose_folder),
      initialPath = selectedFolder,
      onDismiss = { showFolderPicker = false },
      onFolderSelected = { path ->
        showFolderPicker = false
        viewModel.onFolderSelected(path)
      },
    )
  }
}

@Composable
private fun ContextChipBar(
  selectedFolder: String?,
  recursive: Boolean,
  onChooseFolder: () -> Unit,
  onRecursiveChanged: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  val folderLabel =
    remember(selectedFolder) {
      selectedFolder?.takeIf { it.isNotBlank() }?.let { File(it).name.ifBlank { it } }
    } ?: stringResource(R.string.ai_chat_choose_folder)

  Row(
    modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    FilterChip(
      selected = !selectedFolder.isNullOrBlank(),
      onClick = onChooseFolder,
      leadingIcon = {
        Icon(
          imageVector = Icons.Rounded.FolderOpen,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
      },
      label = {
        Text(
          text = folderLabel,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      },
      colors =
        FilterChipDefaults.filterChipColors(
          containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
        ),
      modifier =
        Modifier.widthIn(max = 220.dp).heightIn(min = 48.dp).testTag("ai_chat_folder_chip"),
    )

    Spacer(modifier = Modifier.weight(1f))

    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
      modifier =
        Modifier.heightIn(min = 48.dp)
          .clickable(
            role = Role.Switch,
            onClick = { onRecursiveChanged(!recursive) },
          )
          .padding(horizontal = 4.dp)
          .testTag("ai_chat_recursive_toggle"),
    ) {
      Text(
        text = stringResource(R.string.ai_chat_recursive),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Switch(
        checked = recursive,
        onCheckedChange = null,
        modifier = Modifier.scale(0.8f),
      )
    }
  }
}

@Composable
private fun ChatContextStatusRow(
  chatContext: com.example.filecommander.ai.chat.ChatContext?,
  onRefresh: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier.heightIn(min = 48.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    val statusText =
      if (chatContext != null) {
        val sizeMb =
          remember(chatContext.totalSizeBytes) {
            val mb = chatContext.totalSizeBytes.coerceAtLeast(0L) / 1_048_576.0
            val formatted = String.format(java.util.Locale.US, "%.1f", mb)
            if (formatted.endsWith(".0")) formatted.dropLast(2) else formatted
          }
        stringResource(
          R.string.ai_chat_context_status,
          chatContext.totalFiles,
          sizeMb,
          chatContext.uniqueExtensionCount,
        )
      } else {
        stringResource(R.string.ai_chat_context_idle)
      }
    Text(
      text = statusText,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.weight(1f).testTag("ai_chat_context_status"),
    )
    IconButton(
      onClick = onRefresh,
      modifier = Modifier.testTag("ai_chat_refresh_button"),
    ) {
      Icon(
        imageVector = Icons.Rounded.Refresh,
        contentDescription = stringResource(R.string.cd_reset_chat_context),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(18.dp),
      )
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AiModeToggleBar(
  mode: AiMode,
  onModeSelected: (AiMode) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors =
    SegmentedButtonDefaults.colors(
      activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
      activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
      inactiveContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
      inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  SingleChoiceSegmentedButtonRow(
    modifier = modifier.testTag("ai_mode_toggle"),
  ) {
    SegmentedButton(
      selected = mode == AiMode.PLAN,
      onClick = { onModeSelected(AiMode.PLAN) },
      shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
      colors = colors,
      icon = {
        Icon(
          imageVector = Icons.Rounded.AutoAwesome,
          contentDescription = null,
          modifier = Modifier.size(16.dp),
        )
      },
      modifier = Modifier.heightIn(min = 48.dp).testTag("ai_mode_plan"),
    ) {
      Text(
        text = stringResource(R.string.ai_mode_plan),
        style = MaterialTheme.typography.labelLarge,
        maxLines = 1,
      )
    }
    SegmentedButton(
      selected = mode == AiMode.CHAT,
      onClick = { onModeSelected(AiMode.CHAT) },
      shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
      colors = colors,
      icon = {
        Icon(
          imageVector = Icons.Rounded.ChatBubbleOutline,
          contentDescription = null,
          modifier = Modifier.size(16.dp),
        )
      },
      modifier = Modifier.heightIn(min = 48.dp).testTag("ai_mode_chat"),
    ) {
      Text(
        text = stringResource(R.string.ai_mode_chat),
        style = MaterialTheme.typography.labelLarge,
        maxLines = 1,
      )
    }
  }
}

@Composable
private fun ChatInputBar(
  mode: AiMode,
  value: String,
  isBusy: Boolean,
  onValueChange: (String) -> Unit,
  onVoiceClick: () -> Unit,
  onSend: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val canSend = value.isNotBlank() && !isBusy
  val canUseVoice = !isBusy
  val placeholderRes =
    if (mode == AiMode.CHAT) R.string.ai_chat_mode_placeholder else R.string.ai_chat_placeholder

  Surface(
    shape = RoundedCornerShape(28.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    tonalElevation = 2.dp,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
    modifier = modifier.testTag("ai_chat_input_container"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
      verticalAlignment = Alignment.Bottom,
      horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Box(
        modifier = Modifier.weight(1f).heightIn(min = 44.dp).padding(vertical = 10.dp),
        contentAlignment = Alignment.CenterStart,
      ) {
        if (value.isEmpty()) {
          Text(
            text = stringResource(placeholderRes),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        BasicTextField(
          value = value,
          onValueChange = onValueChange,
          textStyle =
            MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
          maxLines = 5,
          cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
          keyboardActions =
            KeyboardActions(
              onSend = {
                if (canSend) {
                  onSend()
                }
              },
            ),
          modifier = Modifier.fillMaxWidth().testTag("ai_chat_input"),
        )
      }

      IconButton(
        onClick = onVoiceClick,
        enabled = canUseVoice,
        modifier = Modifier.padding(bottom = 2.dp).testTag("ai_chat_voice_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.Mic,
          contentDescription = stringResource(R.string.cd_voice_input),
          tint =
            if (canUseVoice) {
              MaterialTheme.colorScheme.onSurfaceVariant
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
            },
          modifier = Modifier.size(22.dp),
        )
      }

      IconButton(
        onClick = onSend,
        enabled = canSend,
        modifier = Modifier.padding(bottom = 2.dp).testTag("ai_chat_send_button"),
      ) {
        Surface(
          shape = CircleShape,
          color =
            if (canSend) {
              MaterialTheme.colorScheme.primary
            } else {
              MaterialTheme.colorScheme.surfaceContainerHighest
            },
          contentColor =
            if (canSend) {
              MaterialTheme.colorScheme.onPrimary
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            },
          modifier = Modifier.size(44.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            if (isBusy) {
              CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary,
              )
            } else {
              Icon(
                imageVector = Icons.AutoMirrored.Rounded.Send,
                contentDescription = stringResource(R.string.ai_chat_send),
                modifier = Modifier.size(20.dp),
              )
            }
          }
        }
      }
    }
  }
}
