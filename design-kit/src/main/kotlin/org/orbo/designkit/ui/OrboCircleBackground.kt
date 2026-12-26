package org.orbo.designkit.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import org.orbo.designkit.theme.OrboCoral

/**
 * Large cropped coral circles behind home content, per the design mockups:
 * a coral circle cropped at the top-right, overlapped by a paler secondary
 * circle derived from the theme's high surface container color.
 */
@Composable
fun OrboCircleBackground(modifier: Modifier = Modifier) {
  val secondaryColor = MaterialTheme.colorScheme.surfaceContainerHigh
  Canvas(modifier = modifier.fillMaxSize()) {
    drawCircle(
      color = OrboCoral,
      radius = 230.dp.toPx(),
      center = Offset(x = size.width - 24.dp.toPx(), y = 430.dp.toPx()),
    )
    drawCircle(
      color = secondaryColor,
      radius = 200.dp.toPx(),
      center = Offset(x = size.width + 70.dp.toPx(), y = 580.dp.toPx()),
    )
  }
}
