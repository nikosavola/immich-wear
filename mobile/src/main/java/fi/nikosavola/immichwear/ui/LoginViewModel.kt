package fi.nikosavola.immichwear.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.nikosavola.immichwear.datalayer.Credentials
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
 * [signIn] is injected as a plain suspend function (not a concrete `WatchSignIn`) so tests can
 * supply a fake without touching Play Services - same pattern as :wear's AssetDetailViewModel
 * taking a `fetchPage` lambda instead of an `ImmichRepository`.
 */
class LoginViewModel(
  private val signIn: suspend (serverUrl: String, credentials: Credentials) -> LoginOutcome,
  watchStatus: Flow<WatchStatus> = emptyFlow(),
) : ViewModel() {
  private val mutableUiState = MutableStateFlow<LoginUiState>(LoginUiState.Idle)
  val uiState: StateFlow<LoginUiState> = mutableUiState.asStateFlow()

  // No delay before it stops, so that coming back to the app looks for the watch again.
  val watch: StateFlow<WatchStatus> =
    watchStatus.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), WatchStatus.Checking)

  // Here instead of in the saved state of the screen, which Android writes to disk.
  val password: TextFieldState = TextFieldState()
  val apiKey: TextFieldState = TextFieldState()

  fun send(serverUrl: String, credentials: Credentials): Job = viewModelScope.launch {
    mutableUiState.value = LoginUiState.Sending
    val outcome = signIn(serverUrl, credentials)
    if (outcome is LoginOutcome.Success) {
      password.forget()
      apiKey.forget()
    }
    mutableUiState.value = LoginUiState.Result(outcome)
  }
}

// The history too, or undo would bring a password back.
private fun TextFieldState.forget() {
  clearText()
  undoState.clearHistory()
}
