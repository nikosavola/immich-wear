package fi.nikosavola.immichwear.ui

import android.content.Context
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher.Companion.expectValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.datalayer.Credentials
import fi.nikosavola.immichwear.datalayer.LoginOutcome
import fi.nikosavola.immichwear.datalayer.LoginStats
import fi.nikosavola.immichwear.datalayer.SignInProblem
import fi.nikosavola.immichwear.ui.theme.LoginTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

private const val SERVER_URL = "https://immich.example.com"
private const val API_KEY = "test-api-key"
private const val EMAIL = "demo@example.com"
private const val PASSWORD = "test-password"
private val refused = LoginOutcome.SignInFailed(SignInProblem.REFUSED)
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

  // The form starts with email and password. With an API key it has two fields, the address first.
  private fun typeServerUrlAndApiKey(serverUrl: String, apiKey: String) {
    val switch = composeRule.onAllNodesWithText(string(R.string.login_use_api_key))
    if (switch.fetchSemanticsNodes().isNotEmpty()) switch[0].performScrollTo().performClick()
    val fields = composeRule.onAllNodes(hasSetTextAction())
    fields[0].performTextInput(serverUrl)
    fields[1].performTextInput(apiKey)
  }

  @Test
  fun `send button starts disabled and enables once both fields are filled`() {
    val viewModel = LoginViewModel(signIn = { _, _ -> LoginOutcome.Success(stats = null) })
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }

    typeServerUrlAndApiKey(SERVER_URL, "")
    composeRule.onNodeWithText(string(R.string.login_send_button)).assertIsNotEnabled()

    composeRule.onAllNodes(hasSetTextAction())[1].performTextInput(API_KEY)

    composeRule.onNodeWithText(string(R.string.login_send_button)).assertIsEnabled()
  }

  @Test
  fun `a successful outcome shows the success card`() {
    val viewModel = LoginViewModel(signIn = { _, _ -> LoginOutcome.Success(stats = null) })
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)

    composeRule.onNodeWithText(string(R.string.login_send_button)).performScrollTo().performClick()

    waitForText(string(R.string.login_success))
  }

  @Test
  fun `a successful outcome with stats shows the stats line`() {
    val viewModel =
      LoginViewModel(
        signIn = { _, _ ->
          LoginOutcome.Success(LoginStats(total = 42, images = 40, videos = 2))
        },
      )
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)

    composeRule.onNodeWithText(string(R.string.login_send_button)).performScrollTo().performClick()

    waitForText(string(R.string.login_stats, 42, 40, 2))
  }

  @Test
  fun `a successful outcome with no stats shows no stats line`() {
    val viewModel = LoginViewModel(signIn = { _, _ -> LoginOutcome.Success(stats = null) })
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)

    composeRule.onNodeWithText(string(R.string.login_send_button)).performScrollTo().performClick()
    waitForText(string(R.string.login_success))

    composeRule.onAllNodesWithText("assets on your server", substring = true).assertCountEquals(0)
  }

  @Test
  fun `a failure outcome shows the watch's error message`() {
    val viewModel = LoginViewModel(signIn = { _, _ -> LoginOutcome.Failure("Invalid API key") })
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, "wrong-key")

    composeRule.onNodeWithText(string(R.string.login_send_button)).performScrollTo().performClick()

    waitForText(string(R.string.login_failure, "Invalid API key"))
  }

  @Test
  fun `no paired watch shows the no-watch-found message`() {
    val viewModel = LoginViewModel(signIn = { _, _ -> LoginOutcome.NoWatchFound })
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)

    composeRule.onNodeWithText(string(R.string.login_send_button)).performScrollTo().performClick()

    waitForText(string(R.string.login_no_watch_found))
  }

  @Test
  fun `a send failure shows the send-failed message`() {
    val viewModel = LoginViewModel(signIn = { _, _ -> LoginOutcome.SendFailed })
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)

    composeRule.onNodeWithText(string(R.string.login_send_button)).performScrollTo().performClick()

    waitForText(string(R.string.login_send_failed))
  }

  private fun assertFieldsHold(serverUrl: String, apiKey: String) {
    val fields = composeRule.onAllNodes(hasSetTextAction())
    fields[0].assert(hasText(serverUrl))
    fields[1].assert(hasText(apiKey))
  }

  @Test
  fun `the details leave the form once the watch is connected`() {
    val restorationTester = StateRestorationTester(composeRule)
    val viewModel = LoginViewModel(signIn = { _, _ -> LoginOutcome.Success(stats = null) })
    restorationTester.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)

    composeRule.onNodeWithText(string(R.string.login_send_button)).performScrollTo().performClick()
    waitForText(string(R.string.login_success))

    assertFieldsHold("", "")

    // Rotating the phone must not clear what is typed for another watch.
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)
    restorationTester.emulateSavedInstanceStateRestore()
    assertFieldsHold(SERVER_URL, API_KEY)
  }

  @Test
  fun `the details stay for another try when the sign-in fails`() {
    val viewModel = LoginViewModel(signIn = { _, _ -> LoginOutcome.SendFailed })
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)

    composeRule.onNodeWithText(string(R.string.login_send_button)).performScrollTo().performClick()
    waitForText(string(R.string.login_send_failed))

    assertFieldsHold(SERVER_URL, API_KEY)
  }

  @Test
  fun `a screen reader hears how the sign-in went`() {
    val viewModel = LoginViewModel(signIn = { _, _ -> LoginOutcome.SendFailed })
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)

    composeRule.onNodeWithText(string(R.string.login_send_button)).performScrollTo().performClick()
    waitForText(string(R.string.login_send_failed))

    composeRule
      .onNodeWithText(string(R.string.login_send_failed))
      .assert(expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
  }

  @Test
  fun `typed fields survive a configuration change`() {
    val restorationTester = StateRestorationTester(composeRule)
    val viewModel = LoginViewModel(signIn = { _, _ -> LoginOutcome.Success(stats = null) })
    restorationTester.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)
    composeRule.onNodeWithText(string(R.string.login_send_button)).assertIsEnabled()

    restorationTester.emulateSavedInstanceStateRestore()

    // Still enabled only if both fields' text survived the restore - the button is disabled
    // whenever either field is blank.
    composeRule.onNodeWithText(string(R.string.login_send_button)).assertIsEnabled()
  }

  private fun typeEmailSignIn() {
    val fields = composeRule.onAllNodes(hasSetTextAction())
    fields.assertCountEquals(3)
    fields[0].performTextInput(SERVER_URL)
    fields[1].performTextInput(EMAIL)
    fields[2].performTextInput(PASSWORD)
  }

  private fun clickSignIn() {
    composeRule.onNodeWithText(string(R.string.login_button)).performScrollTo().performClick()
  }

  @Test
  fun `an email and a password are what the form asks for first`() {
    var received: Credentials? = null
    val viewModel =
      LoginViewModel(
        signIn = { _, credentials ->
          received = credentials
          LoginOutcome.Success(stats = null)
        },
      )
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    composeRule.onNodeWithText(string(R.string.login_button)).assertIsNotEnabled()

    typeEmailSignIn()
    clickSignIn()
    waitForText(string(R.string.login_success))

    val sent = received as Credentials.Password
    assertEquals(EMAIL to PASSWORD, sent.email to sent.password)
  }

  @Test
  fun `the keyboard signs in too, once everything is filled in`() {
    var tries = 0
    val viewModel =
      LoginViewModel(
        signIn = { _, _ ->
          tries++
          refused
        },
      )
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    val password = composeRule.onAllNodes(hasSetTextAction())[2]

    password.performImeAction()
    composeRule.waitForIdle()
    assertEquals(0, tries)

    typeEmailSignIn()
    password.performImeAction()
    waitForText(string(R.string.login_refused))
    assertEquals(1, tries)
  }

  @Test
  fun `the password is gone after signing in, also for undo`() {
    val viewModel = LoginViewModel(signIn = { _, _ -> LoginOutcome.Success(stats = null) })
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeEmailSignIn()

    clickSignIn()
    waitForText(string(R.string.login_success))

    assertEquals("", viewModel.password.text.toString())
    assertFalse(viewModel.password.undoState.canUndo)
  }

  @Test
  fun `a password that didn't work stays, but not in the saved state of the screen`() {
    val restorationTester = StateRestorationTester(composeRule)
    var viewModel = LoginViewModel(signIn = { _, _ -> refused })
    restorationTester.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeEmailSignIn()
    clickSignIn()
    waitForText(string(R.string.login_refused))
    assertEquals(PASSWORD, viewModel.password.text.toString())

    // As after Android ended the process: the saved state is back, the view model is a new one.
    viewModel = LoginViewModel(signIn = { _, _ -> refused })
    restorationTester.emulateSavedInstanceStateRestore()

    val fields = composeRule.onAllNodes(hasSetTextAction())
    fields[1].assert(hasText(EMAIL))
    assertEquals("", viewModel.password.text.toString())
    composeRule.onNodeWithText(string(R.string.login_button)).assertIsNotEnabled()
  }

  @Test
  fun `a pasted key isn't in the saved state of the screen either`() {
    val restorationTester = StateRestorationTester(composeRule)
    var viewModel = LoginViewModel(signIn = { _, _ -> refused })
    restorationTester.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeServerUrlAndApiKey(SERVER_URL, API_KEY)

    viewModel = LoginViewModel(signIn = { _, _ -> refused })
    restorationTester.emulateSavedInstanceStateRestore()

    assertFieldsHold(SERVER_URL, "")
  }

  @Test
  fun `each problem on the phone has its own message`() {
    var problem = SignInProblem.REFUSED
    val viewModel = LoginViewModel(signIn = { _, _ -> LoginOutcome.SignInFailed(problem) })
    composeRule.setContent { LoginTheme { LoginScreen(viewModel = viewModel) } }
    typeEmailSignIn()

    val messages =
      mapOf(
        SignInProblem.REFUSED to R.string.login_refused,
        SignInProblem.INVALID_ADDRESS to R.string.login_invalid_address,
        SignInProblem.UNREACHABLE to R.string.login_unreachable,
        SignInProblem.NO_HTTPS to R.string.login_no_https,
        SignInProblem.BAD_CERTIFICATE to R.string.login_bad_certificate,
        SignInProblem.UNEXPECTED_ANSWER to R.string.login_unexpected_answer,
      )
    assertEquals(SignInProblem.entries.toSet(), messages.keys)
    for ((next, message) in messages) {
      problem = next
      clickSignIn()
      waitForText(string(message))
    }
  }
}
