package org.orbo.launcher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import org.orbo.launcher.data.ThemeMode
import org.orbo.launcher.data.clearLaunchCounts
import org.orbo.launcher.data.loadThemeMode
import org.orbo.launcher.data.loadUserName
import org.orbo.launcher.data.saveThemeMode
import org.orbo.launcher.data.saveUserName
import org.orbo.launcher.ui.main.openPhoneSettings
import org.orbo.launcher.ui.theme.OrboTheme

class MainActivity : ComponentActivity() {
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
      OrboTheme(darkTheme = darkTheme) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          MainNavigation(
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
