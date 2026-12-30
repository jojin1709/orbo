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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import org.orbo.designkit.theme.OrboCoral
import org.orbo.designkit.theme.OrboDarkCoralTint
import org.orbo.designkit.theme.OrboLightCoralTint
import org.orbo.designkit.theme.orboAnimationsEnabled

/**
 * Calm, airy Orbo home background in the orbit motif of the launcher icon:
 * a soft coral tint disc cropped at the top-right behind the header, and a
 * coral planet with a thin orbit ring and a small satellite floating in the
 * open space below the search bar. Flat fills only - the three brand colours
 * and one derived coral tint, no gradients, glow or blur.
 *
 * The 360x800dp composition scales with the screen (so tablets get a larger
 * version instead of tiny corner art). With [animated] the tint disc breathes
 * slowly, the planet drifts a few dp and the satellite eases along the ring;
 * the loops are not created when the system animations are off (scale 0).
 */
@Composable
fun OrboCircleBackground(
  modifier: Modifier = Modifier,
  animated: Boolean = true,
) {
  val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
  val tintDisc = if (dark) OrboDarkCoralTint else OrboLightCoralTint
  val planetDrift: State<Float>?
  val satelliteDrift: State<Float>?
  val tintDrift: State<Float>?
  if (animated && orboAnimationsEnabled()) {
    val transition = rememberInfiniteTransition(label = "orboOrbitDrift")
    planetDrift =
      transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec =
          infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
          ),
        label = "planetDrift",
      )
    satelliteDrift =
      transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec =
          infiniteRepeatable(
            animation = tween(durationMillis = 17000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
          ),
        label = "satelliteDrift",
      )
    tintDrift =
      transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec =
          infiniteRepeatable(
            animation = tween(durationMillis = 15000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
          ),
        label = "tintDrift",
      )
  } else {
    planetDrift = null
    satelliteDrift = null
    tintDrift = null
  }
  Canvas(modifier = modifier.fillMaxSize()) {
    val c = planetDrift?.value ?: 0f
    val s = satelliteDrift?.value ?: 0f
    val t = tintDrift?.value ?: 0f
    val w = size.width
    val h = size.height
    // Design space is 360x800dp; scale with the smaller axis so the art keeps
    // its proportions on phones and grows a little on tablets.
    val u = min(w / 360.dp.toPx(), h / 800.dp.toPx()).coerceIn(0.75f, 1.3f)
    fun design(v: Float): Float = v.dp.toPx() * u

    // Soft coral tint disc, cropped at the top-right behind the header.
    drawCircle(
      color = tintDisc,
      radius = design(214f),
      center = Offset(x = w - design(14f), y = design(196f - 8f * t)),
    )

    // Orbit ring with the coral planet and a small satellite on the ring.
    val planetCenter = Offset(x = w - design(64f + 4f * c), y = design(446f + 10f * c))
    val ringRadius = design(104f)
    drawCircle(
      color = OrboCoral.copy(alpha = if (dark) 0.40f else 0.42f),
      radius = ringRadius,
      center = planetCenter,
      style = Stroke(width = 1.5.dp.toPx()),
    )
    drawCircle(color = OrboCoral, radius = design(44f), center = planetCenter)
    val angle = Math.toRadians((212f + 10f * s).toDouble())
    drawCircle(
      color = OrboCoral,
      radius = design(7f),
      center =
        Offset(
          x = planetCenter.x + ringRadius * cos(angle).toFloat(),
          y = planetCenter.y + ringRadius * sin(angle).toFloat(),
        ),
    )
  }
}
