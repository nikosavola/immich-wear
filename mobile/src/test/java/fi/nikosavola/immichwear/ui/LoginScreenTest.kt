package fi.nikosavola.immichwear.ui

import android.content.Context
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.datalayer.LoginOutcome
import fi.nikosavola.immichwear.datalayer.LoginStats
import fi.nikosavola.immichwear.ui.theme.LoginTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SERVER_URL = "https://immich.example.com"
private const val API_KEY = "test-api-key"
private const val WAIT_TIMEOUT_MS = 5_000L

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LoginScreenTest {
  @get:Rule val composeRule = createComposeRule()

  private fun string(resId: Int, vararg args: Any): String =
    ApplicationProvider.getApplicationContext<Context>().getString(resId, *args)

  private fun waitForText(text: String) {
    composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
      composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }
  }

  // The screen has exactly two text-input fields: server URL first, then API key.
  private fun typeServerUrlAndApiKey(serverUrl: String, apiKey: String) {
    val fields = composeRule.onAllNodes(hasSetTextAction())
    fields[0].performTextInput(serverUrl)
    fields[1].performTextInput(apiKey)
  }

  @Test
  fun `send button starts disabled and enables once both fields are filled`() {
    val viewModel = LoginViewModel(sendToWatch = { _, _ -> LoginOutcome.Success(stats = null) })
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }

    composeRule.onNodeWithText(string(R.string.login_send_button)).assertIsNotEnabled()

    typeServerUrlAndApiKey(SERVER_URL, API_KEY)

    composeRule.onNodeWithText(string(R.string.login_send_button)).assertIsEnabled()
  }

  @Test
  fun `a successful outcome shows the success card`() {
    val viewModel = LoginViewModel(sendToWatch = { _, _ -> LoginOutcome.Success(stats = null) })
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)

    composeRule.onNodeWithText(string(R.string.login_send_button)).performClick()

    waitForText(string(R.string.login_success))
  }

  @Test
  fun `a successful outcome with stats shows the stats line`() {
    val viewModel =
      LoginViewModel(
        sendToWatch = { _, _ ->
          LoginOutcome.Success(LoginStats(total = 42, images = 40, videos = 2))
        },
      )
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)

    composeRule.onNodeWithText(string(R.string.login_send_button)).performClick()

    waitForText(string(R.string.login_stats, 42, 40, 2))
  }

  @Test
  fun `a successful outcome with no stats shows no stats line`() {
    val viewModel = LoginViewModel(sendToWatch = { _, _ -> LoginOutcome.Success(stats = null) })
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)

    composeRule.onNodeWithText(string(R.string.login_send_button)).performClick()
    waitForText(string(R.string.login_success))

    composeRule.onAllNodesWithText("assets on your server", substring = true).assertCountEquals(0)
  }

  @Test
  fun `a failure outcome shows the watch's error message`() {
    val viewModel =
      LoginViewModel(sendToWatch = { _, _ -> LoginOutcome.Failure("Invalid API key") })
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, "wrong-key")

    composeRule.onNodeWithText(string(R.string.login_send_button)).performClick()

    waitForText(string(R.string.login_failure, "Invalid API key"))
  }

  @Test
  fun `no paired watch shows the no-watch-found message`() {
    val viewModel = LoginViewModel(sendToWatch = { _, _ -> LoginOutcome.NoWatchFound })
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)

    composeRule.onNodeWithText(string(R.string.login_send_button)).performClick()

    waitForText(string(R.string.login_no_watch_found))
  }

  @Test
  fun `a send failure shows the send-failed message`() {
    val viewModel = LoginViewModel(sendToWatch = { _, _ -> LoginOutcome.SendFailed })
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)

    composeRule.onNodeWithText(string(R.string.login_send_button)).performClick()

    waitForText(string(R.string.login_send_failed))
  }

  private fun assertFieldsHold(serverUrl: String, apiKeyDots: Int) {
    val fields = composeRule.onAllNodes(hasSetTextAction())
    fields[0].assert(hasText(serverUrl))
    // The key is masked.
    fields[1].assert(hasText("\u2022".repeat(apiKeyDots)))
  }

  @Test
  fun `the details leave the form once the watch is connected`() {
    val restorationTester = StateRestorationTester(composeRule)
    val viewModel = LoginViewModel(sendToWatch = { _, _ -> LoginOutcome.Success(stats = null) })
    restorationTester.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)

    composeRule.onNodeWithText(string(R.string.login_send_button)).performClick()
    waitForText(string(R.string.login_success))

    assertFieldsHold("", apiKeyDots = 0)

    // Rotating the phone must not clear what is typed for another watch.
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)
    restorationTester.emulateSavedInstanceStateRestore()
    assertFieldsHold(SERVER_URL, apiKeyDots = API_KEY.length)
  }

  @Test
  fun `the details stay for another try when the sign-in fails`() {
    val viewModel = LoginViewModel(sendToWatch = { _, _ -> LoginOutcome.SendFailed })
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)

    composeRule.onNodeWithText(string(R.string.login_send_button)).performClick()
    waitForText(string(R.string.login_send_failed))

    assertFieldsHold(SERVER_URL, apiKeyDots = API_KEY.length)
  }

  @Test
  @Config(qualifiers = "w1000dp-h700dp")
  fun `the form stays narrow and centered on a wide screen`() {
    val viewModel = LoginViewModel(sendToWatch = { _, _ -> LoginOutcome.NoWatchFound })
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }

    val button = composeRule.onNodeWithText(string(R.string.login_send_button))
    button.assertWidthIsEqualTo(480.dp)
    button.assertLeftPositionInRootIsEqualTo(260.dp)
  }

  // serverUrl and apiKey must use `rememberSaveable`: plain `remember` does not survive activity
  // recreation, so typed input would vanish on a configuration change such as rotating the phone.
  @Test
  fun `typed fields survive a configuration change`() {
    val restorationTester = StateRestorationTester(composeRule)
    val viewModel = LoginViewModel(sendToWatch = { _, _ -> LoginOutcome.Success(stats = null) })
    restorationTester.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)
    composeRule.onNodeWithText(string(R.string.login_send_button)).assertIsEnabled()

    restorationTester.emulateSavedInstanceStateRestore()

    // Still enabled only if both fields' text survived the restore - the button is disabled
    // whenever either field is blank.
    composeRule.onNodeWithText(string(R.string.login_send_button)).assertIsEnabled()
  }
}
