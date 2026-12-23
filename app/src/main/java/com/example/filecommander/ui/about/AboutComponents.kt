package com.example.filecommander.ui.about

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.filecommander.update.AppHubConstants
import com.example.filecommander.update.ReleaseInfo
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * Full-screen futuristic aurora backdrop with drifting radial gradients, a subtle diagonal grid,
 * and twinkling star particles. Animated values are read strictly inside `drawBehind`.
 */
@Composable
internal fun AuroraMeshBackground(
  tokens: AboutThemeTokens,
  modifier: Modifier = Modifier,
) {
  val transition = rememberInfiniteTransition(label = "about_aurora")
  val phase by
    transition.animateFloat(
      initialValue = 0f,
      targetValue = (2.0 * PI).toFloat(),
      animationSpec = infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Restart),
      label = "about_phase",
    )
  val twinkle by
    transition.animateFloat(
      initialValue = 0f,
      targetValue = 1f,
      animationSpec = infiniteRepeatable(tween(3400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
      label = "about_twinkle",
    )

  val stars = remember {
    listOf(
      Offset(0.12f, 0.08f) to 2.2f,
      Offset(0.84f, 0.11f) to 1.8f,
      Offset(0.28f, 0.22f) to 1.4f,
      Offset(0.71f, 0.27f) to 2.0f,
      Offset(0.08f, 0.42f) to 1.6f,
      Offset(0.92f, 0.48f) to 2.1f,
      Offset(0.22f, 0.64f) to 1.5f,
      Offset(0.78f, 0.72f) to 1.9f,
      Offset(0.45f, 0.86f) to 1.7f,
      Offset(0.88f, 0.90f) to 2.2f,
      Offset(0.14f, 0.92f) to 1.5f,
      Offset(0.56f, 0.14f) to 1.4f,
    )
  }

  Box(
    modifier =
      modifier.fillMaxSize().drawBehind {
        drawRect(color = tokens.baseBackground)

        val w = size.width
        val h = size.height

        // Slowly drifting aurora orbs
        val orb1 =
          Offset(
            x = w * (0.22f + 0.18f * cos(phase)),
            y = h * (0.14f + 0.08f * sin(phase)),
          )
        val orb2 =
          Offset(
            x = w * (0.82f + 0.14f * sin(phase * 0.9f)),
            y = h * (0.28f + 0.10f * cos(phase * 0.8f)),
          )
        val orb3 =
          Offset(
            x = w * (0.50f + 0.22f * cos(phase + 1.8f)),
            y = h * (0.78f + 0.09f * sin(phase + 1.2f)),
          )

        val alphaScale = if (tokens.isDark) 0.28f else 0.22f
        drawCircle(
          brush =
            Brush.radialGradient(
              colors = listOf(tokens.auroraPrimary.copy(alpha = alphaScale), Color.Transparent),
              center = orb1,
              radius = w * 0.72f,
            ),
          radius = w * 0.72f,
          center = orb1,
        )
        drawCircle(
          brush =
            Brush.radialGradient(
              colors = listOf(tokens.auroraSecondary.copy(alpha = alphaScale), Color.Transparent),
              center = orb2,
              radius = w * 0.75f,
            ),
          radius = w * 0.75f,
          center = orb2,
        )
        drawCircle(
          brush =
            Brush.radialGradient(
              colors =
                listOf(tokens.auroraTertiary.copy(alpha = alphaScale * 0.8f), Color.Transparent),
              center = orb3,
              radius = w * 0.78f,
            ),
          radius = w * 0.78f,
          center = orb3,
        )

        // Subtle diagonal cyber grid overlay
        val step = 52.dp.toPx()
        var x = -h
        while (x < w + h) {
          drawLine(
            color = tokens.gridColor,
            start = Offset(x, 0f),
            end = Offset(x + h * 0.55f, h),
            strokeWidth = 1.dp.toPx(),
          )
          x += step
        }

        // Twinkling star particles
        stars.forEachIndexed { idx, (pos, radiusDp) ->
          val localAlpha =
            if (idx % 2 == 0) 0.20f + 0.50f * twinkle else 0.65f - 0.45f * twinkle
          val scaledAlpha = if (tokens.isDark) localAlpha else localAlpha * 0.35f
          drawCircle(
            color = tokens.starColor.copy(alpha = scaledAlpha),
            radius = radiusDp.dp.toPx(),
            center = Offset(pos.x * w, pos.y * h),
          )
        }
      }
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HeroIdentityCard(
  currentVersion: String,
  tokens: AboutThemeTokens,
  onDeveloperClick: () -> Unit,
  onBrandClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val transition = rememberInfiniteTransition(label = "about_hero")
  val orbitAngle by
    transition.animateFloat(
      initialValue = 0f,
      targetValue = 360f,
      animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
      label = "about_orbit",
    )
  val pulse by
    transition.animateFloat(
      initialValue = 0.86f,
      targetValue = 1.08f,
      animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
      label = "about_pulse",
    )
  val shimmerShift by
    transition.animateFloat(
      initialValue = 0f,
      targetValue = 900f,
      animationSpec = infiniteRepeatable(tween(3800, easing = LinearEasing), RepeatMode.Restart),
      label = "about_shimmer",
    )

  Surface(
    shape = RoundedCornerShape(28.dp),
    color = tokens.glassSurface,
    border =
      BorderStroke(
        width = 1.2.dp,
        brush = Brush.linearGradient(listOf(tokens.glassBorderStart, tokens.glassBorderEnd)),
      ),
    modifier = modifier.fillMaxWidth().testTag("about_hero_card"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 26.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // Orbital glowing app badge
      Box(
        modifier = Modifier.size(116.dp),
        contentAlignment = Alignment.Center,
      ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
          val center = Offset(size.width / 2f, size.height / 2f)
          val glowRadius = size.minDimension * 0.48f * pulse
          drawCircle(
            brush =
              Brush.radialGradient(
                colors =
                  listOf(
                    tokens.glowCyan.copy(alpha = if (tokens.isDark) 0.36f else 0.24f),
                    tokens.glowViolet.copy(alpha = 0.14f),
                    Color.Transparent,
                  ),
                center = center,
                radius = glowRadius,
              ),
            radius = glowRadius,
            center = center,
          )
          // Outer rotating orbital arc
          val outerInset = 8.dp.toPx()
          drawArc(
            brush = Brush.sweepGradient(listOf(Color.Transparent, tokens.glowCyan, tokens.glowViolet)),
            startAngle = orbitAngle,
            sweepAngle = 210f,
            useCenter = false,
            topLeft = Offset(outerInset, outerInset),
            size = Size(size.width - outerInset * 2, size.height - outerInset * 2),
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
          )
          // Counter-rotating inner orbital arc
          val innerInset = 18.dp.toPx()
          drawArc(
            color = tokens.glowViolet.copy(alpha = 0.65f),
            startAngle = -orbitAngle * 1.4f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(innerInset, innerInset),
            size = Size(size.width - innerInset * 2, size.height - innerInset * 2),
            style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round),
          )
        }

        Surface(
          shape = CircleShape,
          color = Color.Transparent,
          modifier =
            Modifier.size(62.dp)
              .background(
                brush = Brush.linearGradient(listOf(tokens.glowCyan, tokens.glowViolet)),
                shape = CircleShape,
              ),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.RocketLaunch,
              contentDescription = stringResource(R.string.cd_app_logo),
              tint = Color.White,
              modifier = Modifier.size(30.dp),
            )
          }
        }
      }

      // Horizontally shimmering gradient title
      Text(
        text = stringResource(R.string.about_hero_title),
        style =
          MaterialTheme.typography.headlineMedium.merge(
            TextStyle(
              fontWeight = FontWeight.Bold,
              brush =
                Brush.linearGradient(
                  colors = tokens.shimmerColors,
                  start = Offset(shimmerShift - 450f, 0f),
                  end = Offset(shimmerShift + 150f, 0f),
                ),
            )
          ),
        textAlign = TextAlign.Center,
      )

      Text(
        text = stringResource(R.string.about_hero_subtitle),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )

      // Developer & Brand credit row
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
      ) {
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
          modifier =
            Modifier.heightIn(min = 48.dp)
              .clip(CircleShape)
              .clickable(onClick = onDeveloperClick)
              .testTag("about_developer_chip"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Text(
              text = stringResource(R.string.about_crafted_by),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = AppHubConstants.DEVELOPER_NAME,
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }

        Surface(
          shape = CircleShape,
          color = tokens.glowViolet.copy(alpha = if (tokens.isDark) 0.22f else 0.12f),
          border = BorderStroke(1.dp, tokens.glowViolet.copy(alpha = 0.45f)),
          modifier =
            Modifier.heightIn(min = 48.dp)
              .clip(CircleShape)
              .clickable(onClick = onBrandClick)
              .testTag("about_brand_chip"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Verified,
              contentDescription = null,
              tint = tokens.glowCyan,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = AppHubConstants.BRAND_NAME,
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }

      // Three status pills
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(top = 4.dp),
      ) {
        StatusPill(
          text = stringResource(R.string.about_version_format, currentVersion),
          accent = tokens.glowCyan,
          tokens = tokens,
        )
        StatusPill(
          text = stringResource(R.string.about_pill_engine),
          accent = tokens.glowViolet,
          tokens = tokens,
        )
        StatusPill(
          text = stringResource(R.string.about_pill_byok),
          accent = tokens.auroraTertiary,
          tokens = tokens,
        )
      }
    }
  }
}

@Composable
private fun StatusPill(
  text: String,
  accent: Color,
  tokens: AboutThemeTokens,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(999.dp),
    color = accent.copy(alpha = if (tokens.isDark) 0.16f else 0.10f),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.40f)),
    modifier = modifier,
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelSmall,
      fontWeight = FontWeight.Medium,
      color = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
    )
  }
}

@Composable
internal fun UpdateStatusCard(
  state: UpdateState,
  currentVersion: String,
  tokens: AboutThemeTokens,
  onCheckUpdates: () -> Unit,
  onDownloadApk: (String) -> Unit,
  onViewRelease: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val borderBrush =
    when (state) {
      is UpdateState.Available ->
        Brush.linearGradient(listOf(tokens.glowCyan, tokens.auroraTertiary, tokens.glowViolet))
      is UpdateState.UpToDate ->
        Brush.linearGradient(listOf(tokens.successAccent, tokens.glowCyan))
      is UpdateState.Error ->
        Brush.linearGradient(
          listOf(
            MaterialTheme.colorScheme.error.copy(alpha = 0.5f),
            MaterialTheme.colorScheme.outlineVariant,
          )
        )
      else -> Brush.linearGradient(listOf(tokens.glassBorderStart, tokens.glassBorderEnd))
    }

  Surface(
    shape = RoundedCornerShape(24.dp),
    color = tokens.glassSurface,
    border = BorderStroke(1.3.dp, borderBrush),
    modifier = modifier.fillMaxWidth().testTag("about_update_card"),
  ) {
    when (state) {
      UpdateState.Idle -> IdleUpdateContent(tokens = tokens, onCheckUpdates = onCheckUpdates)
      UpdateState.Checking -> CheckingUpdateContent(tokens = tokens)
      is UpdateState.UpToDate ->
        UpToDateContent(
          currentVersion = state.currentVersion,
          tokens = tokens,
          onRecheck = onCheckUpdates,
        )
      is UpdateState.Available ->
        AvailableUpdateContent(
          release = state.release,
          isBuildTag = state.isBuildTag,
          tokens = tokens,
          onDownloadApk = { onDownloadApk(state.release.apkDownloadUrl ?: state.release.htmlUrl) },
          onViewRelease = { onViewRelease(state.release.htmlUrl) },
        )
      is UpdateState.Error ->
        ErrorUpdateContent(
          message = state.message,
          currentVersion = currentVersion,
          onRetry = onCheckUpdates,
        )
    }
  }
}

@Composable
private fun IdleUpdateContent(
  tokens: AboutThemeTokens,
  onCheckUpdates: () -> Unit,
) {
  val interaction = remember { MutableInteractionSource() }
  val pressed by interaction.collectIsPressedAsState()
  val pressScale by
    animateFloatAsState(
      targetValue = if (pressed) 0.96f else 1f,
      animationSpec = spring(dampingRatio = 0.6f, stiffness = 500f),
      label = "check_press_scale",
    )
  val pulseTransition = rememberInfiniteTransition(label = "check_pulse")
  val pulseScale by
    pulseTransition.animateFloat(
      initialValue = 1f,
      targetValue = 1.02f,
      animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
      label = "check_idle_pulse",
    )

  Column(
    modifier = Modifier.fillMaxWidth().padding(20.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Box(
      modifier =
        Modifier.fillMaxWidth()
          .heightIn(min = 52.dp)
          .graphicsLayer {
            val s = pressScale * pulseScale
            scaleX = s
            scaleY = s
          }
          .clip(RoundedCornerShape(16.dp))
          .background(Brush.horizontalGradient(listOf(tokens.glowCyan, tokens.glowViolet)))
          .clickable(interactionSource = interaction, indication = null, onClick = onCheckUpdates)
          .testTag("about_check_updates_button"),
      contentAlignment = Alignment.Center,
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.SystemUpdateAlt,
          contentDescription = null,
          tint = Color.White,
          modifier = Modifier.size(20.dp),
        )
        Text(
          text = stringResource(R.string.about_update_check),
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          color = Color.White,
        )
      }
    }
  }
}

@Composable
private fun CheckingUpdateContent(tokens: AboutThemeTokens) {
  val transition = rememberInfiniteTransition(label = "radar")
  val sweep by
    transition.animateFloat(
      initialValue = 0f,
      targetValue = 360f,
      animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
      label = "radar_sweep",
    )

  Row(
    modifier =
      Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 22.dp).testTag("about_update_checking"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Canvas(modifier = Modifier.size(34.dp)) {
      drawCircle(
        color = tokens.glowCyan.copy(alpha = 0.22f),
        style = Stroke(width = 2.dp.toPx()),
      )
      drawArc(
        brush = Brush.sweepGradient(listOf(Color.Transparent, tokens.glowCyan, tokens.glowViolet)),
        startAngle = sweep,
        sweepAngle = 220f,
        useCenter = false,
        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
      )
    }
    Text(
      text = stringResource(R.string.about_update_checking),
      style = MaterialTheme.typography.titleSmall,
      color = MaterialTheme.colorScheme.onSurface,
    )
  }
}

@Composable
private fun UpToDateContent(
  currentVersion: String,
  tokens: AboutThemeTokens,
  onRecheck: () -> Unit,
) {
  val shimmer = remember { Animatable(0f) }
  LaunchedEffect(currentVersion) {
    shimmer.snapTo(0f)
    shimmer.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
  }

  Row(
    modifier =
      Modifier.fillMaxWidth()
        .drawBehind {
          val p = shimmer.value
          if (p > 0f && p < 1f) {
            val x = p * size.width * 1.4f - size.width * 0.2f
            drawRect(
              brush =
                Brush.linearGradient(
                  colors =
                    listOf(
                      Color.Transparent,
                      tokens.successAccent.copy(alpha = 0.18f),
                      Color.Transparent,
                    ),
                  start = Offset(x - 100f, 0f),
                  end = Offset(x + 100f, size.height),
                )
            )
          }
        }
        .padding(horizontal = 18.dp, vertical = 16.dp)
        .testTag("about_update_uptodate"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Surface(
      shape = CircleShape,
      color = tokens.successContainer,
      modifier = Modifier.size(40.dp),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(
          imageVector = Icons.Rounded.CheckCircle,
          contentDescription = null,
          tint = tokens.successAccent,
          modifier = Modifier.size(22.dp),
        )
      }
    }
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = stringResource(R.string.about_update_latest, currentVersion),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
      )
    }
    TextButton(
      onClick = onRecheck,
      modifier = Modifier.heightIn(min = 48.dp).testTag("about_update_recheck_button"),
    ) {
      Icon(
        imageVector = Icons.Rounded.Refresh,
        contentDescription = null,
        modifier = Modifier.size(16.dp),
      )
      Spacer(modifier = Modifier.width(4.dp))
      Text(text = stringResource(R.string.about_update_recheck))
    }
  }
}

@Composable
private fun AvailableUpdateContent(
  release: ReleaseInfo,
  isBuildTag: Boolean,
  tokens: AboutThemeTokens,
  onDownloadApk: () -> Unit,
  onViewRelease: () -> Unit,
) {
  var notesExpanded by remember { mutableStateOf(false) }

  Column(
    modifier = Modifier.fillMaxWidth().padding(18.dp).testTag("about_update_available"),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Surface(
        shape = CircleShape,
        color = Color.Transparent,
        modifier =
          Modifier.size(38.dp)
            .background(
              Brush.linearGradient(listOf(tokens.glowCyan, tokens.auroraTertiary)),
              CircleShape,
            ),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.Rounded.CloudDownload,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(20.dp),
          )
        }
      }
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text =
            if (isBuildTag) {
              stringResource(R.string.about_update_latest_build, release.tagName)
            } else {
              stringResource(R.string.about_update_available, release.tagName)
            },
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onSurface,
        )
        if (release.name.isNotBlank() && release.name != release.tagName) {
          Text(
            text = release.name,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }

    if (release.body.isNotBlank()) {
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column {
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { notesExpanded = !notesExpanded }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text =
                if (notesExpanded) {
                  stringResource(R.string.about_update_hide_notes)
                } else {
                  stringResource(R.string.about_update_show_notes)
                },
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier.weight(1f),
            )
            Icon(
              imageVector = if (notesExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
            )
          }
          AnimatedVisibility(visible = notesExpanded, enter = fadeIn(), exit = fadeOut()) {
            Text(
              text = release.body,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            )
          }
        }
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Button(
        onClick = onDownloadApk,
        colors = ButtonDefaults.buttonColors(containerColor = tokens.glowViolet),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("about_download_apk_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.CloudDownload,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
          text = stringResource(R.string.about_update_download_apk),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      OutlinedButton(
        onClick = onViewRelease,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        modifier = Modifier.heightIn(min = 48.dp).testTag("about_view_release_button"),
      ) {
        Text(
          text = stringResource(R.string.about_update_view_release),
          maxLines = 1,
        )
      }
    }
  }
}

@Composable
private fun ErrorUpdateContent(
  message: String,
  currentVersion: String,
  onRetry: () -> Unit,
) {
  Row(
    modifier =
      Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp).testTag("about_update_error"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Icon(
      imageVector = Icons.Rounded.ErrorOutline,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.error,
      modifier = Modifier.size(22.dp),
    )
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Text(
        text = message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text = stringResource(R.string.about_version_format, currentVersion),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    TextButton(
      onClick = onRetry,
      modifier = Modifier.heightIn(min = 48.dp).testTag("about_update_retry_button"),
    ) {
      Icon(
        imageVector = Icons.Rounded.Refresh,
        contentDescription = null,
        modifier = Modifier.size(16.dp),
      )
      Spacer(modifier = Modifier.width(4.dp))
      Text(text = stringResource(R.string.about_update_retry))
    }
  }
}

private data class BentoFeature(
  val icon: ImageVector,
  val titleRes: Int,
  val descRes: Int,
  val accent: Color,
)

@Composable
internal fun FeatureBentoGrid(
  tokens: AboutThemeTokens,
  modifier: Modifier = Modifier,
) {
  val features =
    listOf(
      BentoFeature(
        icon = Icons.Rounded.Bolt,
        titleRes = R.string.about_feature_nio_title,
        descRes = R.string.about_feature_nio_desc,
        accent = tokens.glowCyan,
      ),
      BentoFeature(
        icon = Icons.Rounded.AutoAwesome,
        titleRes = R.string.about_feature_ai_title,
        descRes = R.string.about_feature_ai_desc,
        accent = tokens.glowViolet,
      ),
      BentoFeature(
        icon = Icons.Rounded.DashboardCustomize,
        titleRes = R.string.about_feature_tile_title,
        descRes = R.string.about_feature_tile_desc,
        accent = tokens.auroraTertiary,
      ),
      BentoFeature(
        icon = Icons.Rounded.RestoreFromTrash,
        titleRes = R.string.about_feature_trash_title,
        descRes = R.string.about_feature_trash_desc,
        accent = tokens.successAccent,
      ),
    )

  Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    features.chunked(2).forEachIndexed { rowIdx, rowItems ->
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        rowItems.forEachIndexed { colIdx, item ->
          BentoFeatureCard(
            feature = item,
            tokens = tokens,
            delayMillis = (rowIdx * 2 + colIdx) * 75L,
            modifier = Modifier.weight(1f),
          )
        }
      }
    }
  }
}

@Composable
private fun BentoFeatureCard(
  feature: BentoFeature,
  tokens: AboutThemeTokens,
  delayMillis: Long,
  modifier: Modifier = Modifier,
) {
  val enterProgress = remember { Animatable(0f) }
  LaunchedEffect(Unit) {
    delay(delayMillis)
    enterProgress.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
  }

  Surface(
    shape = RoundedCornerShape(20.dp),
    color = tokens.glassSurface,
    border = BorderStroke(1.dp, feature.accent.copy(alpha = 0.28f)),
    modifier =
      modifier.graphicsLayer {
        alpha = enterProgress.value
        translationY = (1f - enterProgress.value) * 28f
      },
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = feature.accent.copy(alpha = if (tokens.isDark) 0.18f else 0.12f),
        modifier = Modifier.size(36.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = feature.icon,
            contentDescription = null,
            tint = feature.accent,
            modifier = Modifier.size(20.dp),
          )
        }
      }
      Text(
        text = stringResource(feature.titleRes),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = stringResource(feature.descRes),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        minLines = 2,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
internal fun ActionLinkRow(
  icon: ImageVector,
  title: String,
  subtitle: String,
  accent: Color,
  tokens: AboutThemeTokens,
  isExternal: Boolean = true,
  testTag: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val interaction = remember { MutableInteractionSource() }
  val pressed by interaction.collectIsPressedAsState()
  val scale by
    animateFloatAsState(
      targetValue = if (pressed) 0.97f else 1f,
      animationSpec = spring(dampingRatio = 0.65f, stiffness = 520f),
      label = "link_press_scale",
    )

  Surface(
    shape = RoundedCornerShape(18.dp),
    color = tokens.glassSurface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(min = 64.dp)
        .graphicsLayer {
          scaleX = scale
          scaleY = scale
        }
        .clip(RoundedCornerShape(18.dp))
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
        .testTag(testTag),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = if (tokens.isDark) 0.20f else 0.12f),
        modifier = Modifier.size(40.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(20.dp),
          )
        }
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = title,
          style = MaterialTheme.typography.bodyLarge,
          fontWeight = FontWeight.Medium,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Icon(
        imageVector =
          if (isExternal) Icons.AutoMirrored.Rounded.OpenInNew else Icons.AutoMirrored.Rounded.KeyboardArrowRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(18.dp),
      )
    }
  }
}
