package org.orbo.launcher.ui.main

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import org.orbo.designkit.theme.OrboCoral

/** Original Orbo glyphs drawn on Canvas (no stock icon sets). */

@Composable
internal fun SearchGlyph(
  modifier: Modifier = Modifier,
  color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
  Canvas(modifier = modifier) {
    val stroke = 2.dp.toPx()
    drawCircle(
      color = color,
      radius = size.minDimension * 0.30f,
      center = Offset(size.width * 0.42f, size.height * 0.42f),
      style = Stroke(stroke),
    )
    drawLine(
      color = color,
      start = Offset(size.width * 0.62f, size.height * 0.62f),
      end = Offset(size.width * 0.88f, size.height * 0.88f),
      strokeWidth = stroke,
      cap = StrokeCap.Round,
    )
  }
}

@Composable
internal fun ChevronUpGlyph(
  modifier: Modifier = Modifier,
  color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
  Canvas(modifier = modifier) {
    val stroke = 2.dp.toPx()
    drawLine(
      color = color,
      start = Offset(size.width * 0.18f, size.height * 0.68f),
      end = Offset(size.width * 0.50f, size.height * 0.32f),
      strokeWidth = stroke,
      cap = StrokeCap.Round,
    )
    drawLine(
      color = color,
      start = Offset(size.width * 0.50f, size.height * 0.32f),
      end = Offset(size.width * 0.82f, size.height * 0.68f),
      strokeWidth = stroke,
      cap = StrokeCap.Round,
    )
  }
}

@Composable
internal fun CloseGlyph(
  modifier: Modifier = Modifier,
  color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
  Canvas(modifier = modifier) {
    val stroke = 2.dp.toPx()
    drawLine(
      color = color,
      start = Offset(size.width * 0.22f, size.height * 0.22f),
      end = Offset(size.width * 0.78f, size.height * 0.78f),
      strokeWidth = stroke,
      cap = StrokeCap.Round,
    )
    drawLine(
      color = color,
      start = Offset(size.width * 0.78f, size.height * 0.22f),
      end = Offset(size.width * 0.22f, size.height * 0.78f),
      strokeWidth = stroke,
      cap = StrokeCap.Round,
    )
  }
}

@Composable
internal fun SettingsGlyph(
  modifier: Modifier = Modifier,
  color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
  // Three fader tracks with outlined knobs - reads as "settings" at a glance.
  // Track lines stop at each knob so the glyph stays transparent and can sit
  // on any background (wallpaper tint, cards, dialogs) without a halo.
  Canvas(modifier = modifier) {
    val stroke = 2.dp.toPx()
    val x0 = size.width * 0.14f
    val x1 = size.width * 0.86f
    val radius = size.minDimension * 0.115f
    val rows =
      listOf(
        Triple(0.25f, 0.36f, radius),
        Triple(0.50f, 0.66f, radius),
        Triple(0.75f, 0.44f, radius),
      )
    rows.forEach { (yFraction, knobFraction, knobRadius) ->
      val y = size.height * yFraction
      val knobX = size.width * knobFraction
      drawLine(
        color = color,
        start = Offset(x0, y),
        end = Offset(knobX - knobRadius, y),
        strokeWidth = stroke,
        cap = StrokeCap.Round,
      )
      drawLine(
        color = color,
        start = Offset(knobX + knobRadius, y),
        end = Offset(x1, y),
        strokeWidth = stroke,
        cap = StrokeCap.Round,
      )
      drawCircle(
        color = color,
        radius = knobRadius,
        center = Offset(knobX, y),
        style = Stroke(stroke),
      )
    }
  }
}

/** Small Orbo orbit mark (coral disc, background-coloured orbit, coral core). */
@Composable
internal fun OrboMark(
  modifier: Modifier = Modifier,
  background: Color = MaterialTheme.colorScheme.background,
) {
  Canvas(modifier = modifier) {
    val r = size.minDimension / 2f
    val center = Offset(size.width / 2f, size.height / 2f)
    drawCircle(color = OrboCoral, radius = r, center = center)
    drawCircle(
      color = background,
      radius = r * 0.50f,
      center = center,
      style = Stroke(r * 0.30f),
    )
    drawCircle(color = OrboCoral, radius = r * 0.24f, center = center)
  }
}
