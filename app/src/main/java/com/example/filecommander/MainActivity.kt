package com.example.filecommander

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.filecommander.engine.ExecutionTracker
import com.example.filecommander.permissions.PermissionManager
import com.example.filecommander.tile.TileRunnerService
import com.example.filecommander.ui.FileCommanderApp
import com.example.filecommander.ui.onboarding.OnboardingScreen
import com.example.filecommander.ui.theme.FileCommanderTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
  private val onboardingRequest = MutableStateFlow(false)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    ExecutionTracker.resetIfStale()
    consumeOnboardingExtra(intent)

    setContent {
      val context = LocalContext.current
      val permissionManager = remember { PermissionManager(context) }
      val permissionState by permissionManager.state.collectAsStateWithLifecycle()
      val requestedOnboarding by onboardingRequest.collectAsStateWithLifecycle()

      // Keep users in onboarding until All Files Access is granted and they tap Continue
      var onboardingDismissed by
        rememberSaveable {
          mutableStateOf(permissionManager.isAllFilesAccessGranted() && !requestedOnboarding)
        }

      // Open onboarding whenever a Quick Settings tile or intent requests show_onboarding=true
      LaunchedEffect(requestedOnboarding) {
        if (requestedOnboarding) {
          onboardingDismissed = false
          onboardingRequest.value = false
        }
      }

      // Re-check permissions and stale execution states whenever returning to the app
      val lifecycleOwner = LocalLifecycleOwner.current
      DisposableEffect(lifecycleOwner, permissionManager) {
        val observer = LifecycleEventObserver { _, event ->
          if (event == Lifecycle.Event.ON_RESUME) {
            permissionManager.refresh()
            ExecutionTracker.resetIfStale()
          }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
      }

      // If All Files Access is later revoked in system Settings, guide the user back to onboarding
      LaunchedEffect(permissionState.allFilesGranted) {
        if (!permissionState.allFilesGranted) {
          onboardingDismissed = false
        }
      }

      val notificationPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
          permissionManager.onNotificationPermissionResult(granted)
        }

      val legacyStoragePermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
          permissionManager.onLegacyStoragePermissionResult()
          if (!permissionManager.isAllFilesAccessGranted()) {
            permissionManager.launchAllFilesAccessSettings(context)
          }
        }

      val requestAllFilesAccess: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
          permissionManager.launchAllFilesAccessSettings(context)
        } else {
          legacyStoragePermissionLauncher.launch(permissionManager.legacyStoragePermissions())
        }
      }

      FileCommanderTheme {
        val showOnboarding = !permissionState.allFilesGranted || !onboardingDismissed

        AnimatedContent(
          targetState = showOnboarding,
          transitionSpec = {
            fadeIn(animationSpec = tween(260)) togetherWith fadeOut(animationSpec = tween(220))
          },
          label = "root_onboarding_transition",
        ) { inOnboarding ->
          if (inOnboarding) {
            OnboardingScreen(
              permissionState = permissionState,
              onGrantAllFilesAccess = requestAllFilesAccess,
              onGrantNotifications = {
                permissionManager.requestNotificationsPermission(notificationPermissionLauncher)
              },
              onOpenNotificationSettings = { permissionManager.launchNotificationSettings(context) },
              onContinue = {
                permissionManager.refresh()
                if (permissionManager.isAllFilesAccessGranted()) {
                  onboardingDismissed = true
                }
              },
            )
          } else {
            FileCommanderApp(
              permissionState = permissionState,
              onGrantAllFilesAccess = requestAllFilesAccess,
            )
          }
        }
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    consumeOnboardingExtra(intent)
  }

  private fun consumeOnboardingExtra(intent: Intent?) {
    if (intent?.getBooleanExtra(TileRunnerService.EXTRA_SHOW_ONBOARDING, false) == true) {
      onboardingRequest.value = true
      intent.removeExtra(TileRunnerService.EXTRA_SHOW_ONBOARDING)
    }
  }
}
