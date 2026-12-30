package org.orbo.launcher.ui.main

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import org.orbo.designkit.theme.orboDurationMs

/**
 * Scale-down press feedback for custom touchables. Pair with
 * `clickable(interactionSource = source, indication = null, ...)` so no stock
 * Material ripple is drawn; motion follows the system animator scale.
 */
@Composable
internal fun Modifier.pressScale(
  interactionSource: MutableInteractionSource,
  pressedScale: Float = 0.95f,
): Modifier {
  val pressed by interactionSource.collectIsPressedAsState()
  val scale by
    animateFloatAsState(
      targetValue = if (pressed) pressedScale else 1f,
      animationSpec = tween(durationMillis = orboDurationMs(90)),
      label = "pressScale",
    )
  return graphicsLayer {
    scaleX = scale
    scaleY = scale
  }
}

/**
 * Short fade + rise + scale entrance. Progress is read inside graphicsLayer so
 * animation frames only invalidate the draw layer, never composition.
 *
 * [enabled] is only consulted for the initial value: turning it off after the
 * first frame (or when returning to an already-entered screen) shows the
 * content immediately without snapping an entrance that is already running.
 * With the system animations off the content starts settled.
 */
@Composable
internal fun Modifier.enterMotion(
  enabled: Boolean = true,
  delayMs: Int = 0,
  durationMs: Int = 240,
  slideUpDp: Int = 16,
  initialScale: Float = 0.96f,
): Modifier {
  val duration = orboDurationMs(durationMs)
  val progress = remember {
    Animatable(if (!enabled || duration == 0) 1f else 0f)
  }
  LaunchedEffect(duration, delayMs) {
    if (progress.value < 1f) {
      progress.animateTo(
        targetValue = 1f,
        animationSpec = tween(durationMillis = duration, delayMillis = delayMs),
      )
    }
  }
  return graphicsLayer {
    val p = progress.value
    alpha = p
    translationY = (1f - p) * slideUpDp.dp.toPx()
    val s = initialScale + (1f - initialScale) * p
    scaleX = s
    scaleY = s
  }
}
