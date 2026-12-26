package org.orbo.launcher

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import org.orbo.launcher.data.ThemeMode
import org.orbo.launcher.data.clearLaunchCounts
import org.orbo.launcher.data.loadThemeMode
import org.orbo.launcher.data.loadUserName
import org.orbo.launcher.data.saveThemeMode
import org.orbo.launcher.data.saveUserName
import org.orbo.launcher.ui.main.openPhoneSettings
import org.orbo.launcher.ui.theme.OrboTheme

class MainActivity : ComponentActivity() {

  /** Incremented on HOME presses so navigation can reset to the home root. */
  val homeResetSignal = mutableIntStateOf(0)

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    homeResetSignal.intValue++
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    enableEdgeToEdge()
    setContent {
      var themeMode by remember { mutableStateOf(loadThemeMode(this)) }
      var userName by remember { mutableStateOf(loadUserName(this)) }
      var countsVersion by remember { mutableIntStateOf(0) }
      val systemDark = isSystemInDarkTheme()
      val darkTheme =
        when (themeMode) {
          ThemeMode.SYSTEM -> systemDark
          ThemeMode.LIGHT -> false
          ThemeMode.DARK -> true
        }
      val view = LocalView.current
      if (!view.isInEditMode) {
        SideEffect {
          val window = (view.context as? Activity)?.window ?: return@SideEffect
          val controller = WindowCompat.getInsetsController(window, view)
          controller.isAppearanceLightStatusBars = !darkTheme
          controller.isAppearanceLightNavigationBars = !darkTheme
        }
      }
      OrboTheme(darkTheme = darkTheme) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          MainNavigation(
            homeResetSignal = homeResetSignal.intValue,
            themeMode = themeMode,
            onThemeModeChange = { mode ->
              saveThemeMode(this, mode)
              themeMode = mode
            },
            userName = userName,
            onSaveUserName = { name ->
              saveUserName(this, name)
              userName = loadUserName(this)
            },
            countsVersion = countsVersion,
            onResetMostUsed = {
              clearLaunchCounts(this)
              countsVersion++
            },
            onOpenPhoneSettings = { openPhoneSettings(this) },
          )
        }
      }
    }
  }
}
