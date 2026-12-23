package com.example.filecommander.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.RuleFolder
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.RuleFolder
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R

/** Navigation route constants for File Commander's NavHost. */
object AppRoutes {
  const val HOME = "home"
  const val RULES = "rules"
  const val AI = "ai"
  const val ABOUT = "about"
  const val AI_REVIEW = "ai/review"
  const val AI_APPLY = "ai/apply"
  const val ARG_TRASH_ROOT = "root"
  const val AI_TRASH = "ai/trash?root={$ARG_TRASH_ROOT}"
  const val EDITOR_NEW = "editor"
  const val EDITOR_WITH_ID = "editor/{ruleId}"
  const val ARG_RULE_ID = "ruleId"
  const val AI_SETTINGS = "ai_settings"

  fun editorRoute(ruleId: String? = null): String =
    if (ruleId.isNullOrBlank()) EDITOR_NEW else "editor/$ruleId"

  fun trashRoute(rootPath: String): String =
    "ai/trash?root=${android.net.Uri.encode(rootPath)}"
}

/** Top-level destinations rendered in the bottom NavigationBar / NavigationRail. */
enum class TopLevelDestination(
  val route: String,
  val labelRes: Int,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
  val testTag: String,
) {
  HOME(
    route = AppRoutes.HOME,
    labelRes = R.string.nav_home,
    selectedIcon = Icons.Rounded.Home,
    unselectedIcon = Icons.Outlined.Home,
    testTag = "nav_home_item",
  ),
  RULES(
    route = AppRoutes.RULES,
    labelRes = R.string.nav_rules,
    selectedIcon = Icons.Rounded.RuleFolder,
    unselectedIcon = Icons.Outlined.RuleFolder,
    testTag = "nav_rules_item",
  ),
  AI(
    route = AppRoutes.AI,
    labelRes = R.string.nav_ai,
    selectedIcon = Icons.Rounded.AutoAwesome,
    unselectedIcon = Icons.Outlined.AutoAwesome,
    testTag = "nav_ai_item",
  ),
  ABOUT(
    route = AppRoutes.ABOUT,
    labelRes = R.string.nav_about,
    selectedIcon = Icons.Rounded.RocketLaunch,
    unselectedIcon = Icons.Outlined.RocketLaunch,
    testTag = "nav_about_item",
  ),
}
