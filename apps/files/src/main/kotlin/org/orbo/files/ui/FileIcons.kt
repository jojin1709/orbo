package org.orbo.files.ui

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import org.orbo.designkit.theme.OrboCoral

/** Original simple glyphs for Files (drawn, no icon font/package). */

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
fun FolderGlyph(modifier: Modifier = Modifier) {
  Canvas(modifier = modifier) {
    val w = size.width
    val h = size.height
    val path =
      Path().apply {
        moveTo(w * 0.08f, h * 0.28f)
        lineTo(w * 0.42f, h * 0.28f)
        lineTo(w * 0.54f, h * 0.42f)
        lineTo(w * 0.92f, h * 0.42f)
        quadraticBezierTo(w * 0.98f, h * 0.42f, w * 0.98f, h * 0.50f)
        lineTo(w * 0.98f, h * 0.82f)
        quadraticBezierTo(w * 0.98f, h * 0.92f, w * 0.88f, h * 0.92f)
        lineTo(w * 0.12f, h * 0.92f)
        quadraticBezierTo(w * 0.02f, h * 0.92f, w * 0.02f, h * 0.82f)
        lineTo(w * 0.02f, h * 0.38f)
        quadraticBezierTo(w * 0.02f, h * 0.28f, w * 0.12f, h * 0.28f)
        close()
      }
    drawPath(path = path, color = OrboCoral)
  }
}

@Composable
fun FileGlyph(modifier: Modifier = Modifier) {
  val color = MaterialTheme.colorScheme.onSurfaceVariant
  Canvas(modifier = modifier) {
    val stroke = 2.dp.toPx()
    val w = size.width
    val h = size.height
    val path =
      Path().apply {
        moveTo(w * 0.28f, h * 0.08f)
        lineTo(w * 0.58f, h * 0.08f)
        lineTo(w * 0.78f, h * 0.28f)
        lineTo(w * 0.78f, h * 0.92f)
        lineTo(w * 0.28f, h * 0.92f)
        close()
      }
    drawPath(path = path, color = color, style = Stroke(stroke))
    drawLine(
      color = color,
      start = Offset(w * 0.58f, h * 0.08f),
      end = Offset(w * 0.58f, h * 0.28f),
      strokeWidth = stroke,
      cap = StrokeCap.Round,
    )
    drawLine(
      color = color,
      start = Offset(w * 0.58f, h * 0.28f),
      end = Offset(w * 0.78f, h * 0.28f),
      strokeWidth = stroke,
      cap = StrokeCap.Round,
    )
    drawLine(
      color = color,
      start = Offset(w * 0.40f, h * 0.52f),
      end = Offset(w * 0.66f, h * 0.52f),
      strokeWidth = stroke,
      cap = StrokeCap.Round,
    )
    drawLine(
      color = color,
      start = Offset(w * 0.40f, h * 0.68f),
      end = Offset(w * 0.66f, h * 0.68f),
      strokeWidth = stroke,
      cap = StrokeCap.Round,
    )
  }
}
