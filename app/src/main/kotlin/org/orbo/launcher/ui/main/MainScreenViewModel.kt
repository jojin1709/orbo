package org.orbo.launcher.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import org.orbo.launcher.data.InstalledApp
import org.orbo.launcher.data.LauncherAppRepository
import org.orbo.launcher.ui.main.MainScreenUiState.Success
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class MainScreenViewModel(dataRepository: LauncherAppRepository) : ViewModel() {
  val uiState: StateFlow<MainScreenUiState> =
    dataRepository.apps
      .map<List<InstalledApp>, MainScreenUiState>(::Success)
      .catch { emit(MainScreenUiState.Error(it)) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MainScreenUiState.Loading)
}

sealed interface MainScreenUiState {
  object Loading : MainScreenUiState

  data class Error(val throwable: Throwable) : MainScreenUiState

  data class Success(val apps: List<InstalledApp>) : MainScreenUiState
}
