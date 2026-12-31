package fi.nikosavola.immichwear.ui.settings

import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.annotation.StringRes
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher.Companion.expectValue
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyNotDefined
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import fi.nikosavola.immichwear.API_KEY
import fi.nikosavola.immichwear.BuildConfig
import fi.nikosavola.immichwear.FakeImmich
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.assumeFormOnWatch
import fi.nikosavola.immichwear.datalayer.phoneAppOpener
import fi.nikosavola.immichwear.string
import fi.nikosavola.immichwear.waitForText
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val EMAIL = "user@example.com"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsScreenTest {
  @get:Rule val composeRule = createComposeRule()

  @get:Rule internal val immich = FakeImmich()

  // Tapping Connect replaces the button that a screen reader was on.
  private fun assertIsSpoken(@StringRes status: Int) {
    composeRule
      .onNodeWithText(string(status))
      .assert(expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
  }

  // The screen has exactly two text-input fields: server URL first, then API key.
  private fun typeServerUrlAndApiKey(serverUrl: String, apiKey: String) {
    val fields = composeRule.onAllNodes(hasSetTextAction())
    fields[0].performTextInput(serverUrl)
    fields[1].performTextInput(apiKey)
  }

  @Test
  fun `signed-out screen shows both fields and a disabled connect button`() {
    assumeFormOnWatch()
    val viewModel = SettingsViewModel(immich.repository, immich.settingsStore)

    composeRule.setContent { SettingsScreen(viewModel = viewModel) }

    composeRule.waitForText(string(R.string.settings_server_url_label))
    composeRule.onNodeWithText(string(R.string.settings_connect_button)).assertIsNotEnabled()
  }

  @Test
  fun `a screen reader hears the name of each field once`() {
    val viewModel = SettingsViewModel(immich.repository, immich.settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel, supportsDirectLogin = true) }
    composeRule.waitForText(string(R.string.settings_server_url_label))

    for (label in listOf(R.string.settings_server_url_label, R.string.settings_api_key_label)) {
      val named = hasText(string(label)) or hasContentDescription(string(label))
      val spoken = keyNotDefined(SemanticsProperties.HideFromAccessibility)
      composeRule.onAllNodes(named and spoken).assertCountEquals(1)
    }
  }

  @Test
  fun `the keyboard is asked not to correct the server address`() {
    val viewModel = SettingsViewModel(immich.repository, immich.settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel, supportsDirectLogin = true) }
    composeRule.waitForText(string(R.string.settings_server_url_label))
    val field = composeRule.onAllNodes(hasSetTextAction())[0]
    field.performClick()
    composeRule.waitForIdle()

    val editor = EditorInfo()
    val view = (field.fetchSemanticsNode().root as ViewRootForTest).view
    composeRule.runOnUiThread { assertNotNull(view.onCreateInputConnection(editor)) }

    assertEquals(0, editor.inputType and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT)
  }

  @Test
  fun `connect button stays disabled until both fields are filled`() {
    assumeFormOnWatch()
    val viewModel = SettingsViewModel(immich.repository, immich.settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel) }
    composeRule.waitForText(string(R.string.settings_server_url_label))

    composeRule.onAllNodes(hasSetTextAction())[0].performTextInput("immich.example.com")

    composeRule.onNodeWithText(string(R.string.settings_connect_button)).assertIsNotEnabled()
  }

  @Test
  fun `entering a server url and api key enables the connect button`() {
    assumeFormOnWatch()
    val viewModel = SettingsViewModel(immich.repository, immich.settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel) }
    composeRule.waitForText(string(R.string.settings_server_url_label))

    typeServerUrlAndApiKey("immich.example.com", "secret-key")

    composeRule.onNodeWithText(string(R.string.settings_connect_button)).assertIsEnabled()
  }

  @Test
  fun `connecting successfully briefly shows a success confirmation, then the signed-in screen`() {
    assumeFormOnWatch()
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    val viewModel = SettingsViewModel(immich.repository, immich.settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel) }
    composeRule.waitForText(string(R.string.settings_server_url_label))

    typeServerUrlAndApiKey(immich.url, API_KEY)
    composeRule.onNodeWithText(string(R.string.settings_connect_button)).performClick()

    composeRule.waitForText(string(R.string.settings_connect_success))
    composeRule.waitForText(string(R.string.settings_signed_in))
  }

  @Test
  fun `the keyboard connects from the key once both fields are filled`() {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    val viewModel = SettingsViewModel(immich.repository, immich.settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel, supportsDirectLogin = true) }
    composeRule.waitForText(string(R.string.settings_server_url_label))
    val fields = composeRule.onAllNodes(hasSetTextAction())
    fields[1].performTextInput(API_KEY)
    fields[1].performImeAction()
    composeRule.runOnIdle { assertEquals(0, immich.server.requestCount) }

    fields[0].performTextInput(immich.url)
    fields[1].performImeAction()

    composeRule.waitForText(string(R.string.settings_connect_success))
  }

  @Test
  fun `back closes the keyboard and keeps what was typed`() {
    val viewModel = SettingsViewModel(immich.repository, immich.settingsStore)
    lateinit var back: OnBackPressedDispatcher
    composeRule.setContent {
      back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
      SettingsScreen(viewModel = viewModel, supportsDirectLogin = true)
    }
    composeRule.waitForText(string(R.string.settings_server_url_label))
    val field = composeRule.onAllNodes(hasSetTextAction())[0]
    field.performTextInput("nas")
    field.assertIsFocused()

    composeRule.runOnIdle { back.onBackPressed() }

    field.assertIsNotFocused().assertTextEquals("nas")
    // The next one leaves the screen.
    composeRule.runOnIdle { assertFalse(back.hasEnabledCallbacks()) }
  }

  @Test
  fun `a rejected connect attempt briefly shows a failure confirmation, then the error`() {
    assumeFormOnWatch()
    immich.server.enqueue(MockResponse().setResponseCode(401))
    val viewModel = SettingsViewModel(immich.repository, immich.settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel) }
    composeRule.waitForText(string(R.string.settings_server_url_label))

    val serverUrl = immich.url
    typeServerUrlAndApiKey(serverUrl, "wrong-key")
    composeRule.onNodeWithText(string(R.string.settings_connect_button)).performClick()

    composeRule.waitForText(string(R.string.settings_connect_failed))
    assertIsSpoken(R.string.settings_connect_failed)
    composeRule.waitForText(string(R.string.error_unauthorized))
    assertIsSpoken(R.string.error_unauthorized)
    // The fields keep their text through the Connecting to SignedOut(error) transition, so a
    // rejected attempt does not force a full retype.
    composeRule.onAllNodes(hasSetTextAction())[0].assertTextContains(serverUrl)
  }

  @Test
  fun `a server that doesn't answer is reported and its address stays`() {
    val serverUrl = immich.url
    immich.server.shutdown()
    val viewModel = SettingsViewModel(immich.repository, immich.settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel, supportsDirectLogin = true) }
    composeRule.waitForText(string(R.string.settings_server_url_label))

    typeServerUrlAndApiKey(serverUrl, API_KEY)
    composeRule.onNodeWithText(string(R.string.settings_connect_button)).performClick()

    composeRule.waitForText(string(R.string.error_offline))
    composeRule.onAllNodes(hasSetTextAction())[0].assertTextContains(serverUrl)
  }

  @Test
  fun `the key is not left in the form after signing out`() {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    val viewModel = SettingsViewModel(immich.repository, immich.settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel, supportsDirectLogin = true) }
    composeRule.waitForText(string(R.string.settings_server_url_label))
    typeServerUrlAndApiKey(immich.url, API_KEY)
    composeRule.onNodeWithText(string(R.string.settings_connect_button)).performClick()
    composeRule.waitForText(string(R.string.settings_signed_in))

    viewModel.signOut()

    composeRule.waitForText(string(R.string.settings_server_url_label))
    composeRule.onNodeWithText(string(R.string.settings_connect_button)).assertIsNotEnabled()
  }

  @Test
  fun `signing out requires a confirmation before it takes effect`() {
    assumeFormOnWatch()
    runBlocking { immich.settingsStore.save(immich.url, API_KEY, EMAIL) }
    val viewModel = SettingsViewModel(immich.repository, immich.settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel) }
    composeRule.waitForText(string(R.string.settings_signed_in))

    composeRule.onNodeWithText(string(R.string.settings_sign_out_button)).performClick()
    composeRule.waitForText(string(R.string.settings_sign_out_confirm_message))

    composeRule
      .onNodeWithContentDescription(string(R.string.settings_sign_out_button))
      .performClick()

    composeRule.waitForText(string(R.string.settings_server_url_label))
  }

  @Test
  fun `flips to signed in when the companion app writes settings independently`() {
    assumeFormOnWatch()
    val viewModel = SettingsViewModel(immich.repository, immich.settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel) }
    composeRule.waitForText(string(R.string.settings_server_url_label))

    // Simulates PhoneLoginListenerService calling immich.repository.connect() while Settings is
    // open -
    // not this screen's own Connect button, which already has its own coverage above.
    runBlocking { immich.settingsStore.save(immich.url, API_KEY, EMAIL) }

    composeRule.waitForText(string(R.string.settings_signed_in))
  }

  @Test
  fun `playstore flavor hides direct entry and shows the companion-app-required message`() {
    val viewModel = SettingsViewModel(immich.repository, immich.settingsStore)

    composeRule.setContent {
      SettingsScreen(viewModel = viewModel, supportsDirectLogin = false, supportsPhoneLogin = true)
    }

    composeRule.waitForText(string(R.string.settings_companion_app_required))
    composeRule.onAllNodesWithText(string(R.string.settings_server_url_label)).assertCountEquals(0)
    composeRule.onAllNodesWithText(string(R.string.settings_connect_button)).assertCountEquals(0)
  }

  @Test
  fun `direct flavor shows the companion-app hint alongside the entry fields`() {
    val viewModel = SettingsViewModel(immich.repository, immich.settingsStore)

    composeRule.setContent {
      SettingsScreen(viewModel = viewModel, supportsDirectLogin = true, supportsPhoneLogin = true)
    }

    composeRule.waitForText(string(R.string.settings_companion_app_hint))
    composeRule.onNodeWithText(string(R.string.settings_connect_button)).assertIsNotEnabled()
  }

  @Test
  fun `a build the phone can't sign in to doesn't recommend the companion app`() {
    val viewModel = SettingsViewModel(immich.repository, immich.settingsStore)

    composeRule.setContent {
      SettingsScreen(viewModel = viewModel, supportsDirectLogin = true, supportsPhoneLogin = false)
    }

    composeRule.waitForText(string(R.string.settings_server_url_label))
    composeRule.onAllNodesWithText("companion", substring = true).assertCountEquals(0)
  }

  @Test
  fun `cancelling the sign-out confirmation stays signed in`() {
    runBlocking { immich.settingsStore.save(immich.url, API_KEY, EMAIL) }
    val viewModel = SettingsViewModel(immich.repository, immich.settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel) }
    composeRule.waitForText(string(R.string.settings_signed_in))

    composeRule.onNodeWithText(string(R.string.settings_sign_out_button)).performClick()
    composeRule.waitForText(string(R.string.settings_sign_out_confirm_message))

    composeRule.onNodeWithContentDescription("Dismiss").performClick()

    composeRule.waitForText(string(R.string.settings_signed_in))
  }

  @Test
  @Config(qualifiers = "w227dp-h227dp-round")
  fun `the phone app can be opened from the watch`() {
    var works = false
    val viewModel = SettingsViewModel(immich.repository, immich.settingsStore)
    composeRule.setContent {
      SettingsScreen(viewModel, supportsDirectLogin = false, openPhoneApp = { works })
    }
    composeRule.waitForText(string(R.string.settings_open_phone_app))
    val button = composeRule.onNodeWithText(string(R.string.settings_open_phone_app))

    button.performClick()
    composeRule.waitForText(string(R.string.settings_phone_app_failed))
    composeRule.waitForIdle()
    composeRule.onNodeWithText(string(R.string.settings_phone_app_failed)).assertIsDisplayed()
    assertIsSpoken(R.string.settings_phone_app_failed)

    works = true
    button.performClick()
    composeRule.waitForText(string(R.string.settings_phone_app_opened))
  }

  @Test
  fun `only the build for Google Play offers its phone app`() {
    val viewModel = SettingsViewModel(immich.repository, immich.settingsStore)
    val opener = phoneAppOpener(ApplicationProvider.getApplicationContext())
    composeRule.setContent {
      SettingsScreen(viewModel, supportsDirectLogin = true, openPhoneApp = opener)
    }
    composeRule.waitForText(string(R.string.settings_server_url_label))

    composeRule
      .onAllNodesWithText(string(R.string.settings_open_phone_app))
      .assertCountEquals(if (BuildConfig.FLAVOR == "playstore") 1 else 0)
  }
}
