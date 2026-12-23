package com.example.filecommander.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.filecommander.data.ServiceLocator
import com.example.filecommander.permissions.PermissionState
import com.example.filecommander.ui.about.AboutScreen
import com.example.filecommander.ui.ai.AiSettingsScreen
import com.example.filecommander.ui.ai.apply.AiApplyProgressScreen
import com.example.filecommander.ui.ai.chat.AiChatScreen
import com.example.filecommander.ui.ai.review.PlanReviewScreen
import com.example.filecommander.ui.ai.trash.TrashScreen
import com.example.filecommander.ui.editor.RuleEditorScreen
import com.example.filecommander.ui.home.HomeScreen
import com.example.filecommander.ui.home.HomeViewModel
import com.example.filecommander.ui.navigation.AppRoutes
import com.example.filecommander.ui.navigation.TopLevelDestination
import com.example.filecommander.ui.rules.RulesListScreen

/**
 * Main navigation shell hosting Home, Rules, and Rule Editor destinations with an adaptive
 * NavigationBar (compact/medium) or NavigationRail (expanded width).
 */
@Composable
fun FileCommanderApp(
  permissionState: PermissionState,
  onGrantAllFilesAccess: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val homeViewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory)
  val homeUiState by homeViewModel.uiState.collectAsStateWithLifecycle()

  // Re-read ExecutionTracker.state and battery optimization status on resume.
  DisposableEffect(lifecycleOwner, homeViewModel, context) {
    homeViewModel.refreshSystemState(context)
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        homeViewModel.refreshSystemState(context)
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  val navController = rememberNavController()
  val navBackStackEntry by navController.currentBackStackEntryAsState()
  val currentDestination = navBackStackEntry?.destination
  val showTopLevelNav =
    TopLevelDestination.entries.any { destination ->
      currentDestination?.hierarchy?.any { it.route == destination.route } == true
    }

  val navigateToTopLevel: (TopLevelDestination) -> Unit = { destination ->
    navController.navigate(destination.route) {
      popUpTo(navController.graph.findStartDestination().id) { saveState = true }
      launchSingleTop = true
      restoreState = true
    }
  }

  BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    val useNavigationRail = maxWidth >= 840.dp

    Scaffold(
      modifier = Modifier.fillMaxSize(),
      containerColor = MaterialTheme.colorScheme.background,
      contentWindowInsets = WindowInsets.safeDrawing,
      bottomBar = {
        if (showTopLevelNav && !useNavigationRail) {
          NavigationBar(
            windowInsets = WindowInsets.navigationBars,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
          ) {
            TopLevelDestination.entries.forEach { destination ->
              val selected =
                currentDestination?.hierarchy?.any { it.route == destination.route } == true
              val label = stringResource(destination.labelRes)
              NavigationBarItem(
                selected = selected,
                onClick = { navigateToTopLevel(destination) },
                icon = {
                  Icon(
                    imageVector =
                      if (selected) destination.selectedIcon else destination.unselectedIcon,
                    contentDescription = label,
                  )
                },
                label = { Text(text = label) },
                modifier = Modifier.testTag(destination.testTag),
              )
            }
          }
        }
      },
    ) { innerPadding ->
      Row(
        modifier = Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding),
      ) {
        if (showTopLevelNav && useNavigationRail) {
          NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
            TopLevelDestination.entries.forEach { destination ->
              val selected =
                currentDestination?.hierarchy?.any { it.route == destination.route } == true
              val label = stringResource(destination.labelRes)
              NavigationRailItem(
                selected = selected,
                onClick = { navigateToTopLevel(destination) },
                icon = {
                  Icon(
                    imageVector =
                      if (selected) destination.selectedIcon else destination.unselectedIcon,
                    contentDescription = label,
                  )
                },
                label = { Text(text = label) },
                modifier = Modifier.testTag(destination.testTag),
              )
            }
          }
        }

        NavHost(
          navController = navController,
          startDestination = AppRoutes.HOME,
          modifier = Modifier.weight(1f).fillMaxSize(),
          enterTransition = { fadeIn(animationSpec = tween(220)) },
          exitTransition = { fadeOut(animationSpec = tween(180)) },
          popEnterTransition = { fadeIn(animationSpec = tween(220)) },
          popExitTransition = { fadeOut(animationSpec = tween(180)) },
        ) {
          composable(AppRoutes.HOME) {
            HomeScreen(
              uiState = homeUiState,
              allFilesGranted = permissionState.allFilesGranted,
              onRunNow = { homeViewModel.startRun(context) },
              onCancelRun = { homeViewModel.cancelRun(context) },
              onGrantAllFilesAccess = onGrantAllFilesAccess,
              onAllowBatteryOptimization = {
                homeViewModel.openBatteryOptimizationSettings(context)
              },
              onDismissBatteryBanner = { homeViewModel.dismissBatteryBanner() },
              onOpenRules = { navigateToTopLevel(TopLevelDestination.RULES) },
              onCreateRule = { navController.navigate(AppRoutes.editorRoute()) },
            )
          }

          composable(AppRoutes.RULES) {
            RulesListScreen(
              onCreateRule = { navController.navigate(AppRoutes.editorRoute()) },
              onEditRule = { ruleId -> navController.navigate(AppRoutes.editorRoute(ruleId)) },
            )
          }

          composable(AppRoutes.EDITOR_NEW) {
            RuleEditorScreen(
              ruleId = null,
              onNavigateBack = { navController.popBackStack() },
            )
          }

          composable(
            route = AppRoutes.EDITOR_WITH_ID,
            arguments =
              listOf(
                navArgument(AppRoutes.ARG_RULE_ID) {
                  type = NavType.StringType
                  nullable = false
                }
              ),
          ) { backStackEntry ->
            val ruleId = backStackEntry.arguments?.getString(AppRoutes.ARG_RULE_ID)
            RuleEditorScreen(
              ruleId = ruleId,
              onNavigateBack = { navController.popBackStack() },
            )
          }
          composable(AppRoutes.AI) { backStackEntry ->
            val savedState = backStackEntry.savedStateHandle
            AiChatScreen(
              onOpenSettings = { navController.navigate(AppRoutes.AI_SETTINGS) },
              onOpenTrash = { rootPath ->
                navController.navigate(AppRoutes.trashRoute(rootPath))
              },
              onNavigateToReview = {
                savedState["ai_review_open"] = true
                savedState["ai_apply_confirmed"] = false
                navController.navigate(AppRoutes.AI_REVIEW)
              },
              consumeReviewOutcome = {
                val reviewWasOpen = savedState.get<Boolean>("ai_review_open") == true
                if (!reviewWasOpen) {
                  null
                } else {
                  val confirmed = savedState.get<Boolean>("ai_apply_confirmed") == true
                  savedState["ai_review_open"] = false
                  savedState["ai_apply_confirmed"] = false
                  confirmed
                }
              },
            )
          }
          composable(AppRoutes.AI_REVIEW) {
            PlanReviewScreen(
              onNavigateBack = { navController.popBackStack() },
              onNavigateToApply = {
                runCatching {
                  navController.getBackStackEntry(AppRoutes.AI).savedStateHandle["ai_apply_confirmed"] =
                    true
                }
                navController.navigate(AppRoutes.AI_APPLY) {
                  popUpTo(AppRoutes.AI_REVIEW) { inclusive = true }
                }
              },
            )
          }
          composable(AppRoutes.AI_APPLY) {
            AiApplyProgressScreen(
              onDone = {
                navController.popBackStack(AppRoutes.AI, inclusive = false)
              },
              onOpenTrash = {
                val rootPath =
                  ServiceLocator.aiPlanSessionHolder.current.value?.plan?.root?.toAbsolutePath()?.toString()
                if (!rootPath.isNullOrBlank()) {
                  navController.navigate(AppRoutes.trashRoute(rootPath)) {
                    popUpTo(AppRoutes.AI_APPLY) { inclusive = true }
                  }
                } else {
                  navController.popBackStack(AppRoutes.AI, inclusive = false)
                }
              },
            )
          }
          composable(
            route = AppRoutes.AI_TRASH,
            arguments =
              listOf(
                navArgument(AppRoutes.ARG_TRASH_ROOT) {
                  type = NavType.StringType
                  defaultValue = ""
                }
              ),
          ) { backStackEntry ->
            val rootArg = backStackEntry.arguments?.getString(AppRoutes.ARG_TRASH_ROOT).orEmpty()
            val decodedRoot = android.net.Uri.decode(rootArg)
            TrashScreen(
              rootPath = decodedRoot,
              onNavigateBack = { navController.popBackStack() },
            )
          }
          composable(AppRoutes.AI_SETTINGS) {
            AiSettingsScreen(onNavigateBack = { navController.popBackStack() })
          }
          composable(AppRoutes.ABOUT) {
            AboutScreen()
          }
        }
      }
    }
  }
}
