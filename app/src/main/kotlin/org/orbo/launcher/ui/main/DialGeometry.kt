package org.orbo.launcher.ui.main

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.orbo.launcher.data.InstalledApp

/**
 * Pure geometry for the half-circle app dial (unit-tested).
 *
 * Angles run from 180 degrees (straight left of the focal point) to 270
 * degrees (straight up). The dial's focal point sits near the bottom-end
 * corner, shifted left by [DIAL_FOCAL_X_INSET_DP] and up by the caller's
 * bottom inset, so the topmost tile stays fully on screen.
 */
internal const val DIAL_FOCAL_X_INSET_DP = 44f

/** Half of a 56dp tile, in dp. */
internal const val DIAL_TILE_HALF_DP = 28f

/**
 * Apps shown in the half-circle dial: most-used apps first (in their existing
 * order), then the remaining apps in A-Z order, de-duplicated, up to [limit].
 * With no launch history this is simply the first [limit] apps A-Z; with one
 * launch history the dial still fills with other apps instead of showing a
 * single lonely tile.
 */
internal fun dialApps(
  apps: List<InstalledApp>,
  mostUsedApps: List<InstalledApp>,
  limit: Int = 6,
): List<InstalledApp> {
  if (limit <= 0) return emptyList()
  val seen = HashSet<String>(limit)
  val result = ArrayList<InstalledApp>(limit)
  for (app in mostUsedApps + apps) {
    if (result.size >= limit) break
    if (seen.add("${app.packageName}/${app.className}")) result.add(app)
  }
  return result
}

internal fun dialAngleDegrees(index: Int, count: Int): Float =
  if (count <= 1) 225f else 180f + 90f * index.toFloat() / (count - 1).toFloat()

/** Tile center offset (x, y) from the focal point, in the same unit as [radius]. */
internal fun dialTileOffset(angleDegrees: Float, radius: Float): Pair<Float, Float> {
  val rad = Math.toRadians(angleDegrees.toDouble())
  return Pair((radius * cos(rad)).toFloat(), (radius * sin(rad)).toFloat())
}

/**
 * Index of the tile under ([pointerX], [pointerY]) in a full-screen overlay
 * of [widthPx] x [heightPx], or null when the pointer is not within
 * `tileHalfPx + hitSlopPx` of any tile center. Nearest tile wins.
 */
internal fun dialHitTest(
  pointerX: Float,
  pointerY: Float,
  widthPx: Float,
  heightPx: Float,
  focalXInsetPx: Float,
  focalYInsetPx: Float,
  radiusPx: Float,
  tileHalfPx: Float,
  hitSlopPx: Float,
  count: Int,
): Int? {
  if (count <= 0) return null
  var bestIndex: Int? = null
  var bestDistance = Float.MAX_VALUE
  val maxDistance = tileHalfPx + hitSlopPx
  for (index in 0 until count) {
    val (dx, dy) = dialTileOffset(dialAngleDegrees(index, count), radiusPx)
    val cx = widthPx - focalXInsetPx + dx
    val cy = heightPx - focalYInsetPx + dy
    val distance = hypot(pointerX - cx, pointerY - cy)
    if (distance <= maxDistance && distance < bestDistance) {
      bestDistance = distance
      bestIndex = index
    }
  }
  return bestIndex
}
