package com.example.filecommander.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.RuleFolder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.RuleFolder
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R

/** Navigation route constants for File Commander's NavHost. */
object AppRoutes {
  const val HOME = "home"
  const val RULES = "rules"
  const val EDITOR_NEW = "editor"
  const val EDITOR_WITH_ID = "editor/{ruleId}"
  const val ARG_RULE_ID = "ruleId"
  const val AI_SETTINGS = "ai_settings"

  fun editorRoute(ruleId: String? = null): String =
    if (ruleId.isNullOrBlank()) EDITOR_NEW else "editor/$ruleId"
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
}
