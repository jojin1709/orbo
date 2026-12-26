package org.orbo.launcher.ui.theme

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * Animation duration honouring the system animations-off setting:
 * returns 0 when the device animator duration scale is 0 (animations off),
 * otherwise the requested duration (callers keep these within 150–300 ms).
 */
@Composable
fun orboDurationMs(durationMs: Int): Int {
  val context = LocalContext.current
  val scale =
    remember(context) {
      runCatching {
          Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
          )
        }
        .getOrDefault(1f)
    }
  return if (scale == 0f) 0 else durationMs
}
