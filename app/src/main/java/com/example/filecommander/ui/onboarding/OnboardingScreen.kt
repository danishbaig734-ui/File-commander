package com.example.filecommander.ui.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.filecommander.permissions.PermissionState

@Composable
fun OnboardingScreen(
  permissionState: PermissionState,
  onGrantAllFilesAccess: () -> Unit,
  onGrantNotifications: () -> Unit,
  onOpenNotificationSettings: () -> Unit,
  onContinue: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val scrollState = rememberScrollState()

  Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    Column(
      modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Column(
        modifier =
          Modifier.weight(1f)
            .widthIn(max = 600.dp)
            .fillMaxWidth()
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
      ) {
        // Hero banner artwork with rounded framing and bottom scrim
        HeroArtworkCard()

        // Brand badge + title + subtitle
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = MaterialTheme.colorScheme.primaryContainer,
            ) {
              Icon(
                imageVector = Icons.Rounded.Shield,
                contentDescription = stringResource(R.string.cd_app_logo),
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(7.dp).size(18.dp),
              )
            }
            Text(
              text = stringResource(R.string.app_name),
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onBackground,
            )
            Surface(
              shape = RoundedCornerShape(999.dp),
              color =
                if (permissionState.canContinue) {
                  MaterialTheme.colorScheme.tertiaryContainer
                } else {
                  MaterialTheme.colorScheme.secondaryContainer
                },
            ) {
              Text(
                text =
                  if (permissionState.canContinue) {
                    stringResource(R.string.onboarding_status_granted)
                  } else {
                    stringResource(R.string.onboarding_badge)
                  },
                style = MaterialTheme.typography.labelSmall,
                color =
                  if (permissionState.canContinue) {
                    MaterialTheme.colorScheme.onTertiaryContainer
                  } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                  },
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
              )
            }
          }

          Text(
            text = stringResource(R.string.onboarding_title),
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground,
          )

          Text(
            text = stringResource(R.string.onboarding_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        // Permission Step 1: All Files Access
        PermissionCard(
          icon = Icons.Rounded.FolderOpen,
          title = stringResource(R.string.onboarding_all_files_title),
          description = stringResource(R.string.onboarding_all_files_desc),
          granted = permissionState.allFilesGranted,
          statusLabel =
            if (permissionState.allFilesGranted) {
              stringResource(R.string.onboarding_status_granted)
            } else {
              stringResource(R.string.onboarding_status_required)
            },
          actionLabel = stringResource(R.string.onboarding_grant_access),
          actionIcon = Icons.Rounded.OpenInNew,
          onAction = onGrantAllFilesAccess,
          actionTestTag = "grant_all_files_button",
          showPrimaryStyle = true,
        )

        // Permission Step 2: Notifications (interactive on API 33+, informational below)
        PermissionCard(
          icon = Icons.Rounded.NotificationsActive,
          title = stringResource(R.string.onboarding_notifications_title),
          description =
            if (permissionState.requiresNotificationRuntimePermission) {
              stringResource(R.string.onboarding_notifications_desc)
            } else {
              stringResource(R.string.onboarding_notifications_legacy_desc)
            },
          granted = permissionState.notificationsGranted,
          statusLabel =
            if (permissionState.notificationsGranted) {
              stringResource(R.string.onboarding_status_granted)
            } else {
              stringResource(R.string.onboarding_status_optional)
            },
          actionLabel =
            if (permissionState.requiresNotificationRuntimePermission) {
              stringResource(R.string.onboarding_grant_notifications)
            } else {
              null
            },
          actionIcon = Icons.Rounded.NotificationsActive,
          onAction = onGrantNotifications,
          actionTestTag = "grant_notifications_button",
          showPrimaryStyle = false,
          secondaryAction =
            if (
              permissionState.requiresNotificationRuntimePermission &&
                !permissionState.notificationsGranted &&
                permissionState.notificationDeniedOnce
            ) {
              {
                TextButton(
                  onClick = onOpenNotificationSettings,
                  modifier = Modifier.heightIn(min = 48.dp).testTag("open_notification_settings"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(text = stringResource(R.string.home_manage_permissions))
                }
              }
            } else {
              null
            },
        )

        Spacer(modifier = Modifier.height(4.dp))
      }

      // Sticky bottom CTA bar
      Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 2.dp,
        shadowElevation = 6.dp,
      ) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
          Column(
            modifier =
              Modifier.widthIn(max = 600.dp)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Lock,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(14.dp),
            )
            Text(
              text = stringResource(R.string.onboarding_privacy_note),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          Button(
            onClick = onContinue,
            enabled = permissionState.canContinue,
            modifier =
              Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("onboarding_continue_button"),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
          ) {
            Text(
              text = stringResource(R.string.onboarding_continue),
              style = MaterialTheme.typography.labelLarge,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
          }

          if (!permissionState.canContinue) {
            Text(
              text = stringResource(R.string.onboarding_continue_hint),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.Center,
            )
          }
          }
        }
      }
    }
  }
}

@Composable
private fun HeroArtworkCard() {
  Box(
    modifier =
      Modifier.fillMaxWidth()
        .aspectRatio(16f / 9f)
        .clip(RoundedCornerShape(24.dp))
        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
  ) {
    Image(
      painter = painterResource(id = R.drawable.img_onboarding_files),
      contentDescription = stringResource(R.string.cd_onboarding_hero),
      contentScale = ContentScale.Crop,
      modifier = Modifier.fillMaxSize(),
    )
    Box(
      modifier =
        Modifier.fillMaxSize()
          .background(
            Brush.verticalGradient(
              colors =
                listOf(
                  Color.Transparent,
                  MaterialTheme.colorScheme.scrim.copy(alpha = 0.25f),
                )
            )
          )
    )
  }
}

@Composable
private fun PermissionCard(
  icon: ImageVector,
  title: String,
  description: String,
  granted: Boolean,
  statusLabel: String,
  actionLabel: String?,
  actionIcon: ImageVector,
  onAction: () -> Unit,
  actionTestTag: String,
  showPrimaryStyle: Boolean,
  secondaryAction: (@Composable () -> Unit)? = null,
) {
  val borderColor by
    animateColorAsState(
      targetValue =
        if (granted) {
          MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
        } else {
          MaterialTheme.colorScheme.outlineVariant
        },
      label = "permission_card_border",
    )

  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(20.dp),
    color = MaterialTheme.colorScheme.surface,
    tonalElevation = if (granted) 1.dp else 2.dp,
    border = BorderStroke(1.dp, borderColor),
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
          shape = CircleShape,
          color =
            if (granted) {
              MaterialTheme.colorScheme.tertiaryContainer
            } else {
              MaterialTheme.colorScheme.primaryContainer
            },
          modifier = Modifier.size(44.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            AnimatedContent(
              targetState = granted,
              transitionSpec = { fadeIn() togetherWith fadeOut() },
              label = "permission_icon_transition",
            ) { isGranted ->
              Icon(
                imageVector = if (isGranted) Icons.Rounded.CheckCircle else icon,
                contentDescription = null,
                tint =
                  if (isGranted) {
                    MaterialTheme.colorScheme.onTertiaryContainer
                  } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                  },
                modifier = Modifier.size(22.dp),
              )
            }
          }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = statusLabel,
            style = MaterialTheme.typography.labelSmall,
            color =
              if (granted) {
                MaterialTheme.colorScheme.tertiary
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant
              },
          )
        }
      }

      Text(
        text = description,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      if (!granted && actionLabel != null) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (showPrimaryStyle) {
            Button(
              onClick = onAction,
              modifier = Modifier.heightIn(min = 48.dp).testTag(actionTestTag),
              shape = RoundedCornerShape(12.dp),
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = MaterialTheme.colorScheme.primary,
                  contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
              Icon(
                imageVector = actionIcon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(8.dp))
              Text(text = actionLabel, style = MaterialTheme.typography.labelLarge)
            }
          } else {
            FilledTonalButton(
              onClick = onAction,
              modifier = Modifier.heightIn(min = 48.dp).testTag(actionTestTag),
              shape = RoundedCornerShape(12.dp),
            ) {
              Icon(
                imageVector = actionIcon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(8.dp))
              Text(text = actionLabel, style = MaterialTheme.typography.labelLarge)
            }
          }

          secondaryAction?.invoke()
        }
      }
    }
  }
}
