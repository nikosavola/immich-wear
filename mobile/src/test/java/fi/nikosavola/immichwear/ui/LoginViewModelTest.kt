package fi.nikosavola.immichwear.ui

import fi.nikosavola.immichwear.datalayer.Credentials
import fi.nikosavola.immichwear.datalayer.LoginOutcome
import fi.nikosavola.immichwear.datalayer.LoginStats
import fi.nikosavola.immichwear.datalayer.WatchStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val SERVER_URL = "https://immich.example.com"
private val API_KEY = Credentials.ApiKey("test-key")

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {
  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun `starts idle`() {
    val viewModel = LoginViewModel(signIn = { _, _ -> LoginOutcome.Success(stats = null) })

    assertEquals(LoginUiState.Idle, viewModel.uiState.value)
  }

  @Test
  fun `send surfaces a successful outcome with stats`() = runTest {
    val viewModel = LoginViewModel(signIn = { _, _ -> LoginOutcome.Success(LoginStats(7, 5, 2)) })

    viewModel.send(SERVER_URL, API_KEY).join()

    assertEquals(
      LoginUiState.Result(LoginOutcome.Success(LoginStats(7, 5, 2))),
      viewModel.uiState.value,
    )
  }

  @Test
  fun `send passes what was typed through unchanged`() = runTest {
    var received: Pair<String, Credentials>? = null
    val viewModel =
      LoginViewModel(
        signIn = { serverUrl, credentials ->
          received = serverUrl to credentials
          LoginOutcome.Success(stats = null)
        },
      )

    viewModel.send(SERVER_URL, API_KEY).join()

    assertEquals(SERVER_URL to API_KEY, received)
  }

  @Test
  fun `the watch is looked for again after nobody was looking`() = runTest {
    var lookups = 0
    val status = flow {
      lookups++
      emit(WatchStatus.NotConnected)
    }
    val viewModel = LoginViewModel({ _, _ -> LoginOutcome.SendFailed }, status)

    repeat(2) {
      val _ = viewModel.watch.first { it == WatchStatus.NotConnected }
    }
    val whileAppIsOpen = backgroundScope.launch { viewModel.watch.collect {} }
    runCurrent()
    whileAppIsOpen.cancelAndJoin()

    assertTrue("looked $lookups times", lookups >= 2)
  }

  @Test
  fun `send surfaces a failure outcome`() = runTest {
    val viewModel = LoginViewModel(signIn = { _, _ -> LoginOutcome.Failure("Invalid API key") })

    viewModel.send(SERVER_URL, API_KEY).join()

    assertEquals(
      LoginUiState.Result(LoginOutcome.Failure("Invalid API key")),
      viewModel.uiState.value,
    )
  }

  @Test
  fun `send surfaces NoWatchFound and SendFailed outcomes unchanged`() = runTest {
    val noWatch = LoginViewModel(signIn = { _, _ -> LoginOutcome.NoWatchFound })
    val sendFailed = LoginViewModel(signIn = { _, _ -> LoginOutcome.SendFailed })

    noWatch.send(SERVER_URL, API_KEY).join()
    sendFailed.send(SERVER_URL, API_KEY).join()

    assertEquals(LoginUiState.Result(LoginOutcome.NoWatchFound), noWatch.uiState.value)
    assertEquals(LoginUiState.Result(LoginOutcome.SendFailed), sendFailed.uiState.value)
  }
}
