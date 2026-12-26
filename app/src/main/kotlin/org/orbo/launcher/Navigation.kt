package org.orbo.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import org.orbo.launcher.data.ThemeMode
import org.orbo.launcher.ui.main.MainScreen
import org.orbo.launcher.ui.settings.SettingsScreen

@Composable
fun MainNavigation(
  homeResetSignal: Int,
  themeMode: ThemeMode,
  onThemeModeChange: (ThemeMode) -> Unit,
  userName: String,
  onSaveUserName: (String) -> Unit,
  countsVersion: Int,
  onResetMostUsed: () -> Unit,
  onOpenPhoneSettings: () -> Unit,
) {
  val backStack = rememberNavBackStack(Main)

  LaunchedEffect(homeResetSignal) {
    if (homeResetSignal > 0) {
      while (backStack.size > 1) {
        backStack.removeLastOrNull()
      }
    }
  }

  NavDisplay(
    backStack = backStack,
    // Back at the root (home) is consumed and does nothing: pressing Back
    // must never close the launcher. Only pop when a destination was pushed.
    onBack = {
      if (backStack.size > 1) {
        backStack.removeLastOrNull()
      }
    },
    entryProvider =
      entryProvider {
        entry<Main> {
          MainScreen(
            homeResetSignal = homeResetSignal,
            userName = userName,
            countsVersion = countsVersion,
            onOpenSettingsScreen = { backStack.add(Settings) },
            onSaveUserName = onSaveUserName,
          )
        }
        entry<Settings> {
          SettingsScreen(
            themeMode = themeMode,
            onThemeModeChange = onThemeModeChange,
            userName = userName,
            onSaveUserName = onSaveUserName,
            onResetMostUsed = onResetMostUsed,
            onOpenPhoneSettings = onOpenPhoneSettings,
            onBack = {
              if (backStack.size > 1) {
                backStack.removeLastOrNull()
              }
            },
          )
        }
      },
  )
}
