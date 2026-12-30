package org.orbo.designkit.theme

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

/**
 * Motion switch for tests and previews: when false, every Orbo animation
 * behaves as if the system animator scale were 0 (instant, no ambient loops).
 */
val LocalOrboMotionEnabled = staticCompositionLocalOf { true }

/** Current system animator duration scale (0 = animations off). */
@Composable
fun orboAnimatorScale(): Float {
  val context = LocalContext.current
  return remember(context) {
    runCatching {
        Settings.Global.getFloat(
          context.contentResolver,
          Settings.Global.ANIMATOR_DURATION_SCALE,
          1f,
        )
      }
      .getOrDefault(1f)
  }
}

/**
 * True unless motion is switched off by the system ("Remove animations" /
 * animator scale 0) or by [LocalOrboMotionEnabled] (tests, previews).
 */
@Composable
fun orboAnimationsEnabled(): Boolean =
  LocalOrboMotionEnabled.current && orboAnimatorScale() != 0f

/**
 * Animation duration honouring the system animations-off setting:
 * returns 0 when the device animator duration scale is 0 (animations off),
 * otherwise the requested duration (callers keep these short: 90-300 ms).
 */
@Composable
fun orboDurationMs(durationMs: Int): Int =
  if (orboAnimationsEnabled()) durationMs else 0
