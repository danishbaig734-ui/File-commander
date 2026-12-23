package com.example.filecommander.ui.ai

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.filecommander.ui.theme.DarkOnSuccessContainer
import com.example.filecommander.ui.theme.DarkSuccess
import com.example.filecommander.ui.theme.DarkSuccessContainer
import com.example.filecommander.ui.theme.LightOnSuccessContainer
import com.example.filecommander.ui.theme.LightSuccess
import com.example.filecommander.ui.theme.LightSuccessContainer

/**
 * Reusable TopAppBar gear icon button intended for the AI tab to open [AiSettingsScreen].
 */
@Composable
fun AiSettingsActionIcon(
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  IconButton(
    onClick = onClick,
    modifier = modifier.testTag("ai_settings_action_button"),
  ) {
    Icon(
      imageVector = Icons.Outlined.Settings,
      contentDescription = stringResource(R.string.cd_ai_settings),
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiSettingsScreen(
  onNavigateBack: () -> Unit,
  modifier: Modifier = Modifier,
  viewModel: AiSettingsViewModel = viewModel(factory = AiSettingsViewModel.Factory),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  var isKeyVisible by remember { mutableStateOf(false) }
  val snackbarHostState = remember { SnackbarHostState() }
  val savedSnackbarText = stringResource(R.string.ai_settings_saved_snackbar)
  val clearedSnackbarText = stringResource(R.string.ai_settings_key_cleared_snackbar)

  BackHandler(onBack = onNavigateBack)

  LaunchedEffect(uiState.feedback) {
    when (uiState.feedback) {
      AiSettingsFeedback.SAVED -> {
        snackbarHostState.showSnackbar(savedSnackbarText)
        viewModel.consumeFeedback()
      }
      AiSettingsFeedback.KEY_CLEARED -> {
        snackbarHostState.showSnackbar(clearedSnackbarText)
        viewModel.consumeFeedback()
      }
      null -> Unit
    }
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
              text = stringResource(R.string.ai_settings_title),
              style = MaterialTheme.typography.titleLarge,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = stringResource(R.string.ai_settings_subtitle),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        },
        navigationIcon = {
          IconButton(
            onClick = onNavigateBack,
            modifier = Modifier.testTag("ai_settings_back_button"),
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
        PrivacyNoticeCard()

        // API key & model card
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.surfaceContainerLow,
          tonalElevation = 1.dp,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
          ) {
            OutlinedTextField(
              value = uiState.apiKeyInput,
              onValueChange = viewModel::onApiKeyChanged,
              label = { Text(text = stringResource(R.string.ai_settings_api_key_label)) },
              placeholder = { Text(text = stringResource(R.string.ai_settings_api_key_placeholder)) },
              leadingIcon = {
                Icon(
                  imageVector = Icons.Rounded.Key,
                  contentDescription = null,
                )
              },
              trailingIcon = {
                IconButton(
                  onClick = { isKeyVisible = !isKeyVisible },
                  modifier = Modifier.testTag("ai_settings_toggle_key_visibility"),
                ) {
                  Icon(
                    imageVector =
                      if (isKeyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription =
                      stringResource(
                        if (isKeyVisible) R.string.cd_hide_api_key else R.string.cd_show_api_key
                      ),
                  )
                }
              },
              supportingText = {
                Text(
                  text =
                    stringResource(
                      if (uiState.hasSavedKey) {
                        R.string.ai_settings_key_saved_hint
                      } else {
                        R.string.ai_settings_key_missing_hint
                      }
                    )
                )
              },
              singleLine = true,
              visualTransformation =
                if (isKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
              keyboardOptions =
                KeyboardOptions(
                  keyboardType = KeyboardType.Password,
                  autoCorrectEnabled = false,
                ),
              modifier = Modifier.fillMaxWidth().testTag("ai_settings_api_key_input"),
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedTextField(
                value = uiState.modelInput,
                onValueChange = viewModel::onModelChanged,
                label = { Text(text = stringResource(R.string.ai_settings_model_label)) },
                leadingIcon = {
                  Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                  )
                },
                supportingText = {
                  Text(text = stringResource(R.string.ai_settings_model_helper))
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().testTag("ai_settings_model_input"),
              )

              val flashPreset = stringResource(R.string.ai_settings_model_flash)
              val proPreset = stringResource(R.string.ai_settings_model_pro)
              Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                FilterChip(
                  selected = uiState.modelInput.trim() == flashPreset,
                  onClick = { viewModel.onSelectModelPreset(flashPreset) },
                  label = { Text(text = flashPreset, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("ai_settings_preset_flash"),
                )
                FilterChip(
                  selected = uiState.modelInput.trim() == proPreset,
                  onClick = { viewModel.onSelectModelPreset(proPreset) },
                  label = { Text(text = proPreset, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("ai_settings_preset_pro"),
                )
              }
            }

            Button(
              onClick = viewModel::saveSettings,
              enabled = uiState.hasUnsavedChanges && !uiState.isSaving && !uiState.isTesting,
              modifier =
                Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ai_settings_save_button"),
            ) {
              if (uiState.isSaving) {
                CircularProgressIndicator(
                  modifier = Modifier.size(18.dp),
                  strokeWidth = 2.dp,
                  color = MaterialTheme.colorScheme.onPrimary,
                )
              } else {
                Icon(
                  imageVector = Icons.Rounded.Save,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
              }
              Spacer(modifier = Modifier.width(8.dp))
              Text(text = stringResource(R.string.ai_settings_save))
            }
          }
        }

        // Actions & inline test status card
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
            FilledTonalButton(
              onClick = viewModel::testConnection,
              enabled = !uiState.isTesting && !uiState.isSaving,
              modifier =
                Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ai_settings_test_button"),
            ) {
              if (uiState.isTesting) {
                CircularProgressIndicator(
                  modifier = Modifier.size(18.dp),
                  strokeWidth = 2.dp,
                  color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = stringResource(R.string.ai_settings_testing))
              } else {
                Icon(
                  imageVector = Icons.Rounded.NetworkCheck,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = stringResource(R.string.ai_settings_test_connection))
              }
            }

            AnimatedVisibility(
              visible = uiState.testResult != null,
              enter = fadeIn(),
              exit = fadeOut(),
            ) {
              when (val result = uiState.testResult) {
                is ConnectionTestResult.Success -> ConnectionStatusBanner(isSuccess = true, message = stringResource(R.string.ai_settings_test_success))
                is ConnectionTestResult.Error ->
                  ConnectionStatusBanner(
                    isSuccess = false,
                    message =
                      result.message.ifBlank {
                        stringResource(R.string.ai_settings_test_error_fallback)
                      },
                  )
                null -> Unit
              }
            }

            OutlinedButton(
              onClick = viewModel::requestClearKey,
              enabled =
                (uiState.hasSavedKey || uiState.apiKeyInput.isNotBlank()) &&
                  !uiState.isSaving &&
                  !uiState.isTesting,
              colors =
                ButtonDefaults.outlinedButtonColors(
                  contentColor = MaterialTheme.colorScheme.error
                ),
              border =
                BorderStroke(
                  1.dp,
                  if (uiState.hasSavedKey || uiState.apiKeyInput.isNotBlank()) {
                    MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                  } else {
                    MaterialTheme.colorScheme.outlineVariant
                  },
                ),
              modifier =
                Modifier.fillMaxWidth()
                  .heightIn(min = 48.dp)
                  .testTag("ai_settings_clear_key_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(8.dp))
              Text(text = stringResource(R.string.ai_settings_clear_key))
            }
          }
        }
      }
    }
  }

  if (uiState.showClearConfirmDialog) {
    AlertDialog(
      onDismissRequest = viewModel::dismissClearKeyDialog,
      icon = {
        Icon(
          imageVector = Icons.Rounded.DeleteOutline,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.error,
        )
      },
      title = { Text(text = stringResource(R.string.ai_settings_clear_confirm_title)) },
      text = { Text(text = stringResource(R.string.ai_settings_clear_confirm_body)) },
      confirmButton = {
        TextButton(
          onClick = viewModel::confirmClearKey,
          colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
          modifier = Modifier.testTag("ai_settings_clear_confirm_button"),
        ) {
          Text(text = stringResource(R.string.ai_settings_clear_confirm_action))
        }
      },
      dismissButton = {
        TextButton(
          onClick = viewModel::dismissClearKeyDialog,
          modifier = Modifier.testTag("ai_settings_clear_cancel_button"),
        ) {
          Text(text = stringResource(R.string.common_cancel))
        }
      },
    )
  }
}

@Composable
private fun PrivacyNoticeCard(modifier: Modifier = Modifier) {
  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
    modifier = modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
      verticalAlignment = Alignment.Top,
    ) {
      Icon(
        imageVector = Icons.Rounded.Lock,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.size(20.dp).padding(top = 2.dp),
      )
      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = stringResource(R.string.ai_settings_privacy_title),
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        Text(
          text = stringResource(R.string.ai_settings_privacy_body),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
        )
      }
    }
  }
}

@Composable
private fun ConnectionStatusBanner(
  isSuccess: Boolean,
  message: String,
  modifier: Modifier = Modifier,
) {
  val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
  val containerColor =
    when {
      isSuccess && isDarkTheme -> DarkSuccessContainer
      isSuccess -> LightSuccessContainer
      else -> MaterialTheme.colorScheme.errorContainer
    }
  val contentColor =
    when {
      isSuccess && isDarkTheme -> DarkOnSuccessContainer
      isSuccess -> LightOnSuccessContainer
      else -> MaterialTheme.colorScheme.onErrorContainer
    }
  val iconTint =
    when {
      isSuccess && isDarkTheme -> DarkSuccess
      isSuccess -> LightSuccess
      else -> MaterialTheme.colorScheme.error
    }

  Surface(
    shape = MaterialTheme.shapes.medium,
    color = containerColor,
    modifier =
      modifier
        .fillMaxWidth()
        .testTag(if (isSuccess) "ai_settings_test_result_ok" else "ai_settings_test_result_error"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = if (isSuccess) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
        contentDescription = null,
        tint = iconTint,
        modifier = Modifier.size(20.dp),
      )
      Text(
        text = message,
        style = MaterialTheme.typography.bodyMedium,
        color = contentColor,
      )
    }
  }
}
