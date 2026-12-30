package org.orbo.launcher.ui.main

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.espresso.Espresso
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.orbo.designkit.theme.LocalOrboMotionEnabled
import org.orbo.designkit.theme.OrboTheme
import org.orbo.launcher.data.InstalledApp

/**
 * Compose UI tests for the launcher home, search and dial. Motion is switched
 * off through [LocalOrboMotionEnabled] so assertions are deterministic; the
 * animated path is verified separately on the emulator.
 *
 * The keyboard behaviour is the user-reported bug: opening search must not
 * focus the field or raise the IME; tapping the field does.
 */
class LauncherUiTest {

  @get:Rule val composeRule = createAndroidComposeRule<ComponentActivity>()

  private val apps =
    listOf(
      InstalledApp("Calendar", "com.example.calendar", ".CalendarActivity"),
      InstalledApp("Camera", "com.example.camera", ".CameraActivity"),
      InstalledApp("Files", "com.example.files", ".FilesActivity"),
      InstalledApp("Settings", "com.example.settings", ".SettingsActivity"),
    )

  private var launched: InstalledApp? = null

  private fun setLauncher(mostUsed: List<InstalledApp> = apps.take(2)) {
    composeRule.setContent {
      CompositionLocalProvider(LocalOrboMotionEnabled provides false) {
        OrboTheme(darkTheme = false) {
          HomeScreenContent(
            apps = apps,
            userName = "Tester",
            mostUsedApps = mostUsed,
            onAppClick = { app ->
              launched = app
              true
            },
            onOpenSettingsScreen = {},
          )
        }
      }
    }
    composeRule.waitForIdle()
  }

  private fun imeVisible(): Boolean {
    var visible = false
    composeRule.runOnUiThread {
      val content = composeRule.activity.findViewById<View>(android.R.id.content)
      val insets = ViewCompat.getRootWindowInsets(content)
      visible = insets?.isVisible(WindowInsetsCompat.Type.ime()) == true
    }
    return visible
  }

  private fun openSearchByTap() {
    composeRule.onNodeWithText("Search apps...").performClick()
    composeRule.waitForIdle()
  }

  @Test
  fun home_showsGreetingSearchMostUsed() {
    setLauncher()
    composeRule.onNodeWithText("Tester").assertExists()
    composeRule.onNodeWithText("Most Used").assertExists()
    composeRule.onNodeWithText("Search apps...").assertExists()
    composeRule.onNodeWithText("Calendar").assertExists()
    composeRule.onNodeWithText("Camera").assertExists()
  }

  @Test
  fun search_opensWithoutFocusOrKeyboard() {
    setLauncher()
    assertFalse("IME must not be visible on home", imeVisible())
    openSearchByTap()
    composeRule.onNodeWithTag("searchField").assertExists()
    composeRule.onNodeWithTag("searchField").assertIsNotFocused()
    assertFalse("opening search must not raise the keyboard", imeVisible())
    composeRule.onNodeWithText("All apps").assertExists()
    composeRule.onNodeWithText("4 apps").assertExists()
    // All apps are listed immediately, no typing required.
    composeRule.onNodeWithText("Calendar").assertExists()
    composeRule.onNodeWithText("Settings").assertExists()
  }

  @Test
  fun tappingField_showsKeyboard_andTypingFilters() {
    setLauncher()
    openSearchByTap()
    composeRule.onNodeWithTag("searchField").performClick()
    composeRule.waitUntil(10_000) { imeVisible() }
    composeRule.onNodeWithTag("searchField").assertIsFocused()
    composeRule.onNodeWithTag("searchField").performTextInput("cam")
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Camera").assertExists()
    composeRule.onNodeWithText("Calendar").assertDoesNotExist()
    composeRule.onNodeWithText("Files").assertDoesNotExist()
    composeRule.onNodeWithText("Results").assertExists()
    composeRule.onNodeWithText("1 found").assertExists()
  }

  @Test
  fun back_hidesKeyboardFirst_thenClosesSearch() {
    setLauncher()
    openSearchByTap()
    composeRule.onNodeWithTag("searchField").performClick()
    composeRule.waitUntil(10_000) { imeVisible() }
    Espresso.pressBack()
    composeRule.waitUntil(5_000) { !imeVisible() }
    // First Back only hid the keyboard; search is still open.
    composeRule.onNodeWithTag("searchField").assertExists()
    Espresso.pressBack()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Most Used").assertExists()
    assertFalse(imeVisible())
  }

  @Test
  fun clearAndCloseButtons_workAndHideKeyboard() {
    setLauncher()
    openSearchByTap()
    composeRule.onNodeWithTag("searchField").performClick()
    composeRule.waitUntil(10_000) { imeVisible() }
    composeRule.onNodeWithTag("searchField").performTextInput("cam")
    composeRule.waitForIdle()
    composeRule.onNodeWithContentDescription("Clear search").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("All apps").assertExists()
    composeRule.onNodeWithText("Settings").assertExists()
    composeRule.onNodeWithText("cam").assertDoesNotExist()
    composeRule.onNodeWithContentDescription("Close search").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Most Used").assertExists()
    assertFalse(imeVisible())
  }

  @Test
  fun swipeUpHome_opensSearchWithoutKeyboard() {
    setLauncher()
    composeRule.onNodeWithTag("homeContent").performTouchInput {
      swipeUp(startY = bottom - 200f, endY = top + 400f, durationMillis = 250)
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("searchField").assertExists()
    composeRule.onNodeWithText("All apps").assertExists()
    composeRule.onNodeWithTag("searchField").assertIsNotFocused()
    assertFalse(imeVisible())
  }

  @Test
  fun swipeDownOnSearchField_closesSearch() {
    setLauncher()
    openSearchByTap()
    composeRule.onNodeWithTag("searchField").performTouchInput {
      swipeDown(startY = top + 20f, endY = bottom + 900f, durationMillis = 200)
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Most Used").assertExists()
    composeRule.onNodeWithTag("searchField").assertDoesNotExist()
  }

  @Test
  fun dial_tapHandleOpens_andTappingTileLaunches() {
    setLauncher()
    composeRule.onNodeWithContentDescription("Open app dial").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("dialOverlay").assertExists()
    composeRule.onNodeWithContentDescription("Close app dial").assertExists()
    composeRule.onNodeWithContentDescription("Calendar").assertExists()
    composeRule.onNodeWithContentDescription("Camera").assertExists()
    composeRule.onNodeWithContentDescription("Camera").performClick()
    composeRule.waitForIdle()
    assertEquals("Camera", launched?.label)
    composeRule.onNodeWithTag("dialOverlay").assertDoesNotExist()
  }

  @Test
  fun dial_tapOutsideCloses() {
    setLauncher()
    composeRule.onNodeWithContentDescription("Open app dial").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("dialOverlay").performTouchInput { click(Offset(40f, 400f)) }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("dialOverlay").assertDoesNotExist()
  }

  @Test
  fun dial_dragAcrossArc_selectsAndLaunchesDropTarget() {
    // No launch history: the dial falls back to the first apps A-Z (4 here).
    setLauncher(mostUsed = emptyList())
    composeRule.onNodeWithContentDescription("Open app dial").performClick()
    composeRule.waitForIdle()
    val overlay = composeRule.onNodeWithTag("dialOverlay").fetchSemanticsNode().boundsInRoot
    val first = composeRule.onNodeWithContentDescription("Calendar").fetchSemanticsNode().boundsInRoot
    val third = composeRule.onNodeWithContentDescription("Files").fetchSemanticsNode().boundsInRoot
    val start = Offset(first.center.x - overlay.left, first.center.y - overlay.top)
    val end = Offset(third.center.x - overlay.left, third.center.y - overlay.top)
    composeRule.onNodeWithTag("dialOverlay").performTouchInput {
      down(start)
      val steps = 8
      for (i in 1..steps) {
        advanceEventTime(30)
        val t = i / steps.toFloat()
        moveTo(Offset(start.x + (end.x - start.x) * t, start.y + (end.y - start.y) * t))
      }
      advanceEventTime(30)
      up()
    }
    composeRule.waitForIdle()
    assertEquals("Files", launched?.label)
    composeRule.onNodeWithTag("dialOverlay").assertDoesNotExist()
  }
}
