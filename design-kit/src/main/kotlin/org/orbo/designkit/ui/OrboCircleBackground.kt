package org.orbo.designkit.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import org.orbo.designkit.theme.OrboCoral
import org.orbo.designkit.theme.orboAnimationsEnabled

/**
 * Large cropped coral circles behind home content, per the design mockups:
 * a coral circle cropped at the top-right, overlapped by a paler secondary
 * circle derived from the theme's high surface container color.
 *
 * With [animated] the two circles drift very slowly (a few dp over ~11-15 s,
 * reversing) so the home feels alive. The drift values are read inside the
 * draw scope only, and the loops are not created when the system animations
 * are off (animator scale 0).
 */
@Composable
fun OrboCircleBackground(
  modifier: Modifier = Modifier,
  animated: Boolean = true,
) {
  val secondaryColor = MaterialTheme.colorScheme.surfaceContainerHigh
  val primaryDrift: State<Float>?
  val secondaryDrift: State<Float>?
  if (animated && orboAnimationsEnabled()) {
    val transition = rememberInfiniteTransition(label = "orboCircleDrift")
    primaryDrift =
      transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec =
          infiniteRepeatable(
            animation = tween(durationMillis = 11000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
          ),
        label = "primaryDrift",
      )
    secondaryDrift =
      transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec =
          infiniteRepeatable(
            animation = tween(durationMillis = 15000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
          ),
        label = "secondaryDrift",
      )
  } else {
    primaryDrift = null
    secondaryDrift = null
  }
  Canvas(modifier = modifier.fillMaxSize()) {
    val p = primaryDrift?.value ?: 0f
    val s = secondaryDrift?.value ?: 0f
    drawCircle(
      color = OrboCoral,
      radius = (230f + 6f * p).dp.toPx(),
      center =
        Offset(
          x = size.width - 24.dp.toPx(),
          y = (430f + 14f * p).dp.toPx(),
        ),
    )
    drawCircle(
      color = secondaryColor,
      radius = (200f - 5f * s).dp.toPx(),
      center =
        Offset(
          x = size.width + (70f - 10f * s).dp.toPx(),
          y = (580f + 12f * s).dp.toPx(),
        ),
    )
  }
}
