package com.example.filecommander.ui.about

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.filecommander.update.AppHubConstants
import kotlinx.coroutines.launch

/**
 * Futuristic About / Hub screen showcasing app identity, live GitHub Release update checks,
 * core engine capabilities, developer credits, and share/source links.
 */
@Composable
fun AboutScreen(
  modifier: Modifier = Modifier,
  viewModel: AboutViewModel = viewModel(factory = AboutViewModel.Factory),
) {
  val context = LocalContext.current
  val updateState by viewModel.updateState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()

  val backgroundColor = MaterialTheme.colorScheme.background
  val tokens = remember(backgroundColor) { aboutThemeTokens(backgroundColor) }
  val brandToast = stringResource(R.string.about_brand_toast)
  val noBrowserMsg = stringResource(R.string.about_no_browser)
  val shareText = stringResource(R.string.about_share_text, AppHubConstants.RELEASES_URL)
  val shareChooserTitle = stringResource(R.string.about_share_chooser)

  LaunchedEffect(viewModel) {
    viewModel.autoCheckIfNeeded()
  }

  val openExternalUrl: (String) -> Unit = { url ->
    val opened = openBrowserUrl(context, url)
    if (!opened) {
      scope.launch { snackbarHostState.showSnackbar(noBrowserMsg) }
    }
  }

  Box(modifier = modifier.fillMaxSize()) {
    AuroraMeshBackground(tokens = tokens)

    Scaffold(
      modifier = Modifier.fillMaxSize(),
      containerColor = Color.Transparent,
      contentWindowInsets = WindowInsets(0, 0, 0, 0),
      snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
      Box(
        modifier = Modifier.fillMaxSize().padding(innerPadding).systemBarsPadding(),
        contentAlignment = Alignment.TopCenter,
      ) {
        LazyColumn(
          modifier =
            Modifier.widthIn(max = 600.dp).fillMaxSize().testTag("about_scroll_list"),
          contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 28.dp),
          verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          item(key = "hero") {
            HeroIdentityCard(
              currentVersion = viewModel.currentVersion,
              tokens = tokens,
              onDeveloperClick = { openExternalUrl(AppHubConstants.PROFILE_URL) },
              onBrandClick = { scope.launch { snackbarHostState.showSnackbar(brandToast) } },
            )
          }

          item(key = "update") {
            UpdateStatusCard(
              state = updateState,
              currentVersion = viewModel.currentVersion,
              tokens = tokens,
              onCheckUpdates = viewModel::checkForUpdates,
              onDownloadApk = openExternalUrl,
              onViewRelease = openExternalUrl,
            )
          }

          item(key = "features_header") {
            Text(
              text = stringResource(R.string.about_features_title),
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            )
          }

          item(key = "features_grid") {
            FeatureBentoGrid(tokens = tokens)
          }

          item(key = "links_header") {
            Text(
              text = stringResource(R.string.about_links_title),
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            )
          }

          item(key = "links") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
              ActionLinkRow(
                icon = Icons.Rounded.Code,
                title = stringResource(R.string.about_link_repo),
                subtitle = stringResource(R.string.about_link_repo_sub),
                accent = tokens.glowCyan,
                tokens = tokens,
                testTag = "about_link_repo",
                onClick = { openExternalUrl(AppHubConstants.REPO_URL) },
              )
              ActionLinkRow(
                icon = Icons.Rounded.NewReleases,
                title = stringResource(R.string.about_link_releases),
                subtitle = stringResource(R.string.about_link_releases_sub),
                accent = tokens.glowViolet,
                tokens = tokens,
                testTag = "about_link_releases",
                onClick = { openExternalUrl(AppHubConstants.RELEASES_URL) },
              )
              ActionLinkRow(
                icon = Icons.Rounded.Person,
                title = stringResource(R.string.about_link_profile),
                subtitle = stringResource(R.string.about_link_profile_sub),
                accent = tokens.auroraTertiary,
                tokens = tokens,
                testTag = "about_link_profile",
                onClick = { openExternalUrl(AppHubConstants.PROFILE_URL) },
              )
              ActionLinkRow(
                icon = Icons.Rounded.Share,
                title = stringResource(R.string.about_link_share),
                subtitle = stringResource(R.string.about_link_share_sub),
                accent = tokens.successAccent,
                tokens = tokens,
                isExternal = false,
                testTag = "about_link_share",
                onClick = { shareAppLink(context, shareText, shareChooserTitle) },
              )
            }
          }

          item(key = "footer") {
            Text(
              text = stringResource(R.string.about_footer),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.Center,
              modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
            )
          }
        }
      }
    }
  }
}

private fun openBrowserUrl(context: Context, url: String): Boolean =
  runCatching {
    val intent =
      Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    context.startActivity(intent)
    true
  }.getOrDefault(false)

private fun shareAppLink(context: Context, shareText: String, chooserTitle: String) {
  runCatching {
    val sendIntent =
      Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, shareText)
      }
    val chooser =
      Intent.createChooser(sendIntent, chooserTitle).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    context.startActivity(chooser)
  }
}
