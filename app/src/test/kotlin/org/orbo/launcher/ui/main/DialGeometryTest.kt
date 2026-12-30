package org.orbo.launcher.ui.main

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.orbo.launcher.data.InstalledApp

class DialGeometryTest {

  @Test
  fun angles_spanLeftToUp() {
    assertEquals(180f, dialAngleDegrees(0, 4), 0.001f)
    assertEquals(210f, dialAngleDegrees(1, 4), 0.001f)
    assertEquals(240f, dialAngleDegrees(2, 4), 0.001f)
    assertEquals(270f, dialAngleDegrees(3, 4), 0.001f)
  }

  @Test
  fun singleApp_sitsAtArcMiddle() {
    assertEquals(225f, dialAngleDegrees(0, 1), 0.001f)
  }

  @Test
  fun hitTest_returnsTilesOwnIndexAtEachCenter() {
    val width = 1080f
    val height = 2400f
    val focalX = 44f * 3f
    val focalY = 104f * 3f
    val radius = 190f * 3f
    val half = 28f * 3f
    val slop = 22f * 3f
    val count = 6
    for (i in 0 until count) {
      val angle = Math.toRadians(dialAngleDegrees(i, count).toDouble())
      val cx = width - focalX + (radius * cos(angle)).toFloat()
      val cy = height - focalY + (radius * sin(angle)).toFloat()
      assertEquals(
        "tile $i center",
        i,
        dialHitTest(cx, cy, width, height, focalX, focalY, radius, half, slop, count),
      )
    }
  }

  @Test
  fun hitTest_returnsNullFarFromArc_andWhenEmpty() {
    assertNull(dialHitTest(10f, 10f, 1080f, 2400f, 132f, 312f, 570f, 84f, 66f, 6))
    assertNull(dialHitTest(500f, 500f, 1080f, 2400f, 132f, 312f, 570f, 84f, 66f, 0))
  }

  @Test
  fun dialApps_fillsWithRemainingAppsAfterMostUsed() {
    val a = InstalledApp("Calendar", "p.cal", ".A")
    val b = InstalledApp("Camera", "p.cam", ".B")
    val c = InstalledApp("Files", "p.files", ".C")
    val d = InstalledApp("Settings", "p.set", ".D")
    // No history: first apps in order.
    assertEquals(listOf(a, b, c), dialApps(listOf(a, b, c), emptyList()))
    // One most-used app: it leads, the rest fill the arc (no single-tile dial).
    assertEquals(listOf(c, a, b), dialApps(listOf(a, b, c), listOf(c)))
    // De-duplicates and respects the limit.
    assertEquals(listOf(b, a, c), dialApps(listOf(a, b, c, d), listOf(b, a), limit = 3))
    assertEquals(emptyList<InstalledApp>(), dialApps(listOf(a, b), listOf(a), limit = 0))
  }

  @Test
  fun hitTest_picksNearestTileBetweenTwo() {
    val width = 1080f
    val height = 2400f
    val focalX = 132f
    val focalY = 312f
    val radius = 570f
    val half = 84f
    val slop = 66f
    val a0 = Math.toRadians(180.0)
    val a1 = Math.toRadians(198.0)
    val c0x = width - focalX + (radius * cos(a0)).toFloat()
    val c0y = height - focalY + (radius * sin(a0)).toFloat()
    val c1x = width - focalX + (radius * cos(a1)).toFloat()
    val c1y = height - focalY + (radius * sin(a1)).toFloat()
    assertEquals(
      0,
      dialHitTest(
        c0x + (c1x - c0x) * 0.3f,
        c0y + (c1y - c0y) * 0.3f,
        width,
        height,
        focalX,
        focalY,
        radius,
        half,
        slop,
        6,
      ),
    )
    assertEquals(
      1,
      dialHitTest(
        c0x + (c1x - c0x) * 0.7f,
        c0y + (c1y - c0y) * 0.7f,
        width,
        height,
        focalX,
        focalY,
        radius,
        half,
        slop,
        6,
      ),
    )
  }
}
