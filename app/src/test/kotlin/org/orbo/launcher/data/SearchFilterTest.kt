package org.orbo.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchFilterTest {
  private val apps =
    listOf(
      InstalledApp("Calendar", "com.android.calendar", ".CalendarActivity"),
      InstalledApp("Camera", "com.android.camera2", ".CameraActivity"),
      InstalledApp("Settings", "com.android.settings", ".SettingsActivity"),
    )

  @Test
  fun filterApps_blankQueryReturnsAllAppsInOrder() {
    assertEquals(apps, filterApps(apps, ""))
    assertEquals(apps, filterApps(apps, "   "))
  }

  @Test
  fun filterApps_matchesLabelCaseInsensitively() {
    assertEquals(listOf(apps[0], apps[1]), filterApps(apps, "CA"))
    assertEquals(listOf(apps[2]), filterApps(apps, "setting"))
  }

  @Test
  fun filterApps_matchesPackageName() {
    assertEquals(listOf(apps[1]), filterApps(apps, "camera2"))
  }

  @Test
  fun filterApps_noMatchReturnsEmpty() {
    assertEquals(emptyList<InstalledApp>(), filterApps(apps, "zzzz"))
  }
}
