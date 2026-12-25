package org.orbo.launcher.ui.main

import org.orbo.launcher.data.InstalledApp
import org.orbo.launcher.data.LauncherAppRepository
import junit.framework.TestCase.assertEquals
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Test

class MainScreenViewModelTest {
  @Test
  fun uiState_initiallyLoading() = runTest {
    val viewModel = MainScreenViewModel(FakeLauncherAppRepository())
    assertEquals(viewModel.uiState.first(), MainScreenUiState.Loading)
  }

  @Test
  fun uiState_emitsLoadedApps() = runTest {
    val viewModel = MainScreenViewModel(FakeLauncherAppRepository())
    val success =
      viewModel.uiState.first { it is MainScreenUiState.Success }
        as MainScreenUiState.Success
    assertEquals(
      listOf(InstalledApp("Sample", "com.example", ".MainActivity")),
      success.apps,
    )
  }
}

private class FakeLauncherAppRepository : LauncherAppRepository {
  override val apps: Flow<List<InstalledApp>> =
    flow { emit(listOf(InstalledApp("Sample", "com.example", ".MainActivity"))) }
}
