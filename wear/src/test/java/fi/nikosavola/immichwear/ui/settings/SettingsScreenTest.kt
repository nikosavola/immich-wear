package fi.nikosavola.immichwear.ui.settings

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher.Companion.expectValue
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyNotDefined
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.assumeFormOnWatch
import fi.nikosavola.immichwear.data.FakeApiKeyCipher
import fi.nikosavola.immichwear.data.ImmichRepository
import fi.nikosavola.immichwear.data.SettingsStore
import fi.nikosavola.immichwear.data.api.createImmichClients
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

private const val API_KEY = "test-api-key"
private const val EMAIL = "user@example.com"
private const val WAIT_TIMEOUT_MS = 5_000L

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsScreenTest {
  @get:Rule val composeRule = createComposeRule()

  @get:Rule val tempFolder = TemporaryFolder()

  private lateinit var server: MockWebServer
  private lateinit var settingsStore: SettingsStore
  private lateinit var repository: ImmichRepository

  @Before
  fun setUp() {
    server = MockWebServer()
    server.start()
    settingsStore =
      SettingsStore(
        PreferenceDataStoreFactory.create(
          produceFile = { tempFolder.newFile("settings.preferences_pb") },
        ),
        FakeApiKeyCipher(),
      )
    val clients =
      createImmichClients(
        apiKey = settingsStore.apiKeySupplier,
        serverBaseUrl = settingsStore.serverUrlSupplier,
      )
    repository = ImmichRepository(clients.api, settingsStore)
  }

  @After
  fun tearDown() {
    server.shutdown()
  }

  private fun string(@StringRes resId: Int, vararg formatArgs: Any): String =
    ApplicationProvider.getApplicationContext<Context>().getString(resId, *formatArgs)

  private fun waitForText(text: String) {
    composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
      composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }
  }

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
    val viewModel = SettingsViewModel(repository, settingsStore)

    composeRule.setContent { SettingsScreen(viewModel = viewModel) }

    waitForText(string(R.string.settings_server_url_label))
    composeRule.onNodeWithText(string(R.string.settings_connect_button)).assertIsNotEnabled()
  }

  @Test
  fun `a screen reader hears the name of each field once`() {
    val viewModel = SettingsViewModel(repository, settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel, supportsDirectLogin = true) }
    waitForText(string(R.string.settings_server_url_label))

    for (label in listOf(R.string.settings_server_url_label, R.string.settings_api_key_label)) {
      val named = hasText(string(label)) or hasContentDescription(string(label))
      val spoken = keyNotDefined(SemanticsProperties.HideFromAccessibility)
      composeRule.onAllNodes(named and spoken).assertCountEquals(1)
    }
  }

  @Test
  fun `connect button stays disabled until both fields are filled`() {
    assumeFormOnWatch()
    val viewModel = SettingsViewModel(repository, settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel) }
    waitForText(string(R.string.settings_server_url_label))

    composeRule.onAllNodes(hasSetTextAction())[0].performTextInput("immich.example.com")

    composeRule.onNodeWithText(string(R.string.settings_connect_button)).assertIsNotEnabled()
  }

  @Test
  fun `entering a server url and api key enables the connect button`() {
    assumeFormOnWatch()
    val viewModel = SettingsViewModel(repository, settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel) }
    waitForText(string(R.string.settings_server_url_label))

    typeServerUrlAndApiKey("immich.example.com", "secret-key")

    composeRule.onNodeWithText(string(R.string.settings_connect_button)).assertIsEnabled()
  }

  @Test
  fun `connecting successfully briefly shows a success confirmation, then the signed-in screen`() {
    assumeFormOnWatch()
    server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    val viewModel = SettingsViewModel(repository, settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel) }
    waitForText(string(R.string.settings_server_url_label))

    typeServerUrlAndApiKey(server.url("/").toString(), API_KEY)
    composeRule.onNodeWithText(string(R.string.settings_connect_button)).performClick()

    waitForText(string(R.string.settings_connect_success))
    waitForText(string(R.string.settings_signed_in))
  }

  @Test
  fun `a rejected connect attempt briefly shows a failure confirmation, then the error`() {
    assumeFormOnWatch()
    server.enqueue(MockResponse().setResponseCode(401))
    val viewModel = SettingsViewModel(repository, settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel) }
    waitForText(string(R.string.settings_server_url_label))

    val serverUrl = server.url("/").toString()
    typeServerUrlAndApiKey(serverUrl, "wrong-key")
    composeRule.onNodeWithText(string(R.string.settings_connect_button)).performClick()

    waitForText(string(R.string.settings_connect_failed))
    assertIsSpoken(R.string.settings_connect_failed)
    waitForText(string(R.string.error_unauthorized))
    assertIsSpoken(R.string.error_unauthorized)
    // The fields keep their text through the Connecting to SignedOut(error) transition, so a
    // rejected attempt does not force a full retype.
    composeRule.onAllNodes(hasSetTextAction())[0].assertTextContains(serverUrl)
  }

  @Test
  fun `a server that doesn't answer is reported and its address stays`() {
    val serverUrl = server.url("/").toString()
    server.shutdown()
    val viewModel = SettingsViewModel(repository, settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel, supportsDirectLogin = true) }
    waitForText(string(R.string.settings_server_url_label))

    typeServerUrlAndApiKey(serverUrl, API_KEY)
    composeRule.onNodeWithText(string(R.string.settings_connect_button)).performClick()

    waitForText(string(R.string.error_offline))
    composeRule.onAllNodes(hasSetTextAction())[0].assertTextContains(serverUrl)
  }

  @Test
  fun `the key is not left in the form after signing out`() {
    server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    val viewModel = SettingsViewModel(repository, settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel, supportsDirectLogin = true) }
    waitForText(string(R.string.settings_server_url_label))
    typeServerUrlAndApiKey(server.url("/").toString(), API_KEY)
    composeRule.onNodeWithText(string(R.string.settings_connect_button)).performClick()
    waitForText(string(R.string.settings_signed_in))

    viewModel.signOut()

    waitForText(string(R.string.settings_server_url_label))
    composeRule.onNodeWithText(string(R.string.settings_connect_button)).assertIsNotEnabled()
  }

  @Test
  fun `signing out requires a confirmation before it takes effect`() {
    assumeFormOnWatch()
    runBlocking { settingsStore.save(server.url("/").toString(), API_KEY, EMAIL) }
    val viewModel = SettingsViewModel(repository, settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel) }
    waitForText(string(R.string.settings_signed_in))

    composeRule.onNodeWithText(string(R.string.settings_sign_out_button)).performClick()
    waitForText(string(R.string.settings_sign_out_confirm_message))

    composeRule
      .onNodeWithContentDescription(string(R.string.settings_sign_out_button))
      .performClick()

    waitForText(string(R.string.settings_server_url_label))
  }

  @Test
  fun `flips to signed in when the companion app writes settings independently`() {
    assumeFormOnWatch()
    val viewModel = SettingsViewModel(repository, settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel) }
    waitForText(string(R.string.settings_server_url_label))

    // Simulates PhoneLoginListenerService calling repository.connect() while Settings is open -
    // not this screen's own Connect button, which already has its own coverage above.
    runBlocking { settingsStore.save(server.url("/").toString(), API_KEY, EMAIL) }

    waitForText(string(R.string.settings_signed_in))
  }

  @Test
  fun `playstore flavor hides direct entry and shows the companion-app-required message`() {
    val viewModel = SettingsViewModel(repository, settingsStore)

    composeRule.setContent {
      SettingsScreen(viewModel = viewModel, supportsDirectLogin = false, supportsPhoneLogin = true)
    }

    waitForText(string(R.string.settings_companion_app_required))
    composeRule.onAllNodesWithText(string(R.string.settings_server_url_label)).assertCountEquals(0)
    composeRule.onAllNodesWithText(string(R.string.settings_connect_button)).assertCountEquals(0)
  }

  @Test
  fun `direct flavor shows the companion-app hint alongside the entry fields`() {
    val viewModel = SettingsViewModel(repository, settingsStore)

    composeRule.setContent {
      SettingsScreen(viewModel = viewModel, supportsDirectLogin = true, supportsPhoneLogin = true)
    }

    waitForText(string(R.string.settings_companion_app_hint))
    composeRule.onNodeWithText(string(R.string.settings_connect_button)).assertIsNotEnabled()
  }

  @Test
  fun `a build the phone can't sign in to doesn't recommend the companion app`() {
    val viewModel = SettingsViewModel(repository, settingsStore)

    composeRule.setContent {
      SettingsScreen(viewModel = viewModel, supportsDirectLogin = true, supportsPhoneLogin = false)
    }

    waitForText(string(R.string.settings_server_url_label))
    composeRule.onAllNodesWithText("companion", substring = true).assertCountEquals(0)
  }

  @Test
  fun `cancelling the sign-out confirmation stays signed in`() {
    runBlocking { settingsStore.save(server.url("/").toString(), API_KEY, EMAIL) }
    val viewModel = SettingsViewModel(repository, settingsStore)
    composeRule.setContent { SettingsScreen(viewModel = viewModel) }
    waitForText(string(R.string.settings_signed_in))

    composeRule.onNodeWithText(string(R.string.settings_sign_out_button)).performClick()
    waitForText(string(R.string.settings_sign_out_confirm_message))

    composeRule.onNodeWithContentDescription("Dismiss").performClick()

    waitForText(string(R.string.settings_signed_in))
  }
}
