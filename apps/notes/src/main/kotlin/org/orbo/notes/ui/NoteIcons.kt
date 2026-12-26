package org.orbo.notes.ui

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** Original simple glyphs for Notes (drawn, no icon font/package). */

@Composable
fun SearchGlyph(modifier: Modifier = Modifier) {
  val color = MaterialTheme.colorScheme.onSurfaceVariant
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
fun PinGlyph(filled: Boolean, modifier: Modifier = Modifier) {
  val color =
    if (filled) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.onSurfaceVariant
  Canvas(modifier = modifier) {
    val w = size.width
    val h = size.height
    val path =
      Path().apply {
        moveTo(w * 0.25f, h * 0.12f)
        lineTo(w * 0.75f, h * 0.12f)
        lineTo(w * 0.75f, h * 0.88f)
        lineTo(w * 0.50f, h * 0.68f)
        lineTo(w * 0.25f, h * 0.88f)
        close()
      }
    if (filled) {
      drawPath(path = path, color = color)
    } else {
      drawPath(path = path, color = color, style = Stroke(2.dp.toPx()))
    }
  }
}

@Composable
fun TrashGlyph(modifier: Modifier = Modifier) {
  val color = MaterialTheme.colorScheme.onBackground
  Canvas(modifier = modifier) {
    val stroke = 2.dp.toPx()
    fun pt(x: Float, y: Float) = Offset(size.width * x, size.height * y)
    // lid + handle
    drawLine(color, pt(0.16f, 0.29f), pt(0.84f, 0.29f), stroke, StrokeCap.Round)
    drawLine(color, pt(0.38f, 0.29f), pt(0.42f, 0.16f), stroke, StrokeCap.Round)
    drawLine(color, pt(0.42f, 0.16f), pt(0.58f, 0.16f), stroke, StrokeCap.Round)
    drawLine(color, pt(0.58f, 0.16f), pt(0.62f, 0.29f), stroke, StrokeCap.Round)
    // bin sides + bottom
    drawLine(color, pt(0.25f, 0.29f), pt(0.29f, 0.84f), stroke, StrokeCap.Round)
    drawLine(color, pt(0.29f, 0.84f), pt(0.71f, 0.84f), stroke, StrokeCap.Round)
    drawLine(color, pt(0.71f, 0.84f), pt(0.75f, 0.29f), stroke, StrokeCap.Round)
    // inner lines
    drawLine(color, pt(0.42f, 0.42f), pt(0.42f, 0.71f), stroke, StrokeCap.Round)
    drawLine(color, pt(0.58f, 0.42f), pt(0.58f, 0.71f), stroke, StrokeCap.Round)
  }
}
