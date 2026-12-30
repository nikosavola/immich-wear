package fi.nikosavola.immichwear.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.nikosavola.immichwear.datalayer.LoginOutcome
import fi.nikosavola.immichwear.datalayer.WatchStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface LoginUiState {
  data object Idle : LoginUiState

  data object Sending : LoginUiState

  data class Result(val outcome: LoginOutcome) : LoginUiState
}

/**
 * [sendToWatch] is injected as a plain suspend function (not a concrete `WatchLoginSender`) so
 * tests can supply a fake without touching Play Services - same pattern as :wear's
 * AssetDetailViewModel taking a `fetchPage` lambda instead of an `ImmichRepository`.
 */
class LoginViewModel(
  private val sendToWatch: suspend (serverUrl: String, apiKey: String) -> LoginOutcome,
  watchStatus: Flow<WatchStatus> = emptyFlow(),
) : ViewModel() {
  private val mutableUiState = MutableStateFlow<LoginUiState>(LoginUiState.Idle)
  val uiState: StateFlow<LoginUiState> = mutableUiState.asStateFlow()

  // No delay before it stops, so that coming back to the app looks for the watch again.
  val watch: StateFlow<WatchStatus> =
    watchStatus.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), WatchStatus.Checking)

  fun send(serverUrl: String, apiKey: String): Job = viewModelScope.launch {
    mutableUiState.value = LoginUiState.Sending
    mutableUiState.value = LoginUiState.Result(sendToWatch(serverUrl, apiKey))
  }
}
