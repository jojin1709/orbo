package org.orbo.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Test

class MostUsedTest {
  private val camera = InstalledApp("Camera", "com.example.camera", ".CameraActivity")
  private val calendar = InstalledApp("Calendar", "com.example.calendar", ".CalendarActivity")
  private val browser = InstalledApp("Browser", "com.example.browser", ".BrowserActivity")
  private val neverOpened = InstalledApp("Settings", "com.example.settings", ".SettingsActivity")

  @Test
  fun mostUsedApps_ordersByCountDescThenLabelAndExcludesZero() {
    val counts =
      mapOf(
        "com.example.camera/.CameraActivity" to 3,
        "com.example.calendar/.CalendarActivity" to 3,
        "com.example.browser/.BrowserActivity" to 7,
        // neverOpened has no count -> excluded
      )
    val result = mostUsedApps(listOf(camera, calendar, browser, neverOpened), counts)
    // Browser (7) first; Calendar before Camera on the 3-3 tie (label A-Z).
    assertEquals(listOf(browser, calendar, camera), result)
  }

  @Test
  fun mostUsedApps_respectsLimit() {
    val counts =
      mapOf(
        "com.example.camera/.CameraActivity" to 3,
        "com.example.calendar/.CalendarActivity" to 3,
        "com.example.browser/.BrowserActivity" to 7,
      )
    assertEquals(
      listOf(browser, calendar),
      mostUsedApps(listOf(camera, calendar, browser), counts, limit = 2),
    )
  }

  @Test
  fun mostUsedApps_emptyWhenNoCounts() {
    assertEquals(emptyList<InstalledApp>(), mostUsedApps(listOf(camera, calendar), emptyMap()))
  }
}
