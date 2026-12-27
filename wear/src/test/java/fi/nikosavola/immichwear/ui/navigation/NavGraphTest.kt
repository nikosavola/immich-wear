package fi.nikosavola.immichwear.ui.navigation

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavHostController
import androidx.test.core.app.ApplicationProvider
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.data.FakeApiKeyCipher
import fi.nikosavola.immichwear.di.AppContainer
import fi.nikosavola.immichwear.ui.dateOf
import fi.nikosavola.immichwear.ui.nameOf
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

private const val WAIT_TIMEOUT_MS = 5_000L

// Covers only the startDestination override MainActivity threads through from the tile's
// signed-out click extra (see TileLayoutsTest) - the rest of the nav graph's routes are exercised
// end-to-end by EndToEndFlowTest and the individual screen tests.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavGraphTest {
  @get:Rule val composeRule = createComposeRule()

  private fun appContainer(): AppContainer =
    AppContainer(ApplicationProvider.getApplicationContext(), apiKeyCipher = FakeApiKeyCipher())

  private fun string(resId: Int): String =
    ApplicationProvider.getApplicationContext<Context>().getString(resId)

  private fun waitForText(text: String) {
    composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
      composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }
  }

  @Test
  fun `defaults to Home`() {
    composeRule.setContent { ImmichNavHost(appContainer()) }

    waitForText(string(R.string.home_not_connected))
  }

  private fun photoJson(id: String) =
    """{"id": "$id", "type": "IMAGE", "originalFileName": "$id.jpg", "isFavorite": false,""" +
      """ "localDateTime": "${dateOf(id)}"}"""

  @Test
  fun `the viewer comes back to the same photo after the process was recreated`() {
    var library = listOf("a2", "a1")
    val server = MockWebServer()
    server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse =
          if (request.path == "/api/search/metadata") {
            val items = library.joinToString(transform = ::photoJson)
            MockResponse().setBody("""{"assets": {"items": [$items], "nextPage": null}}""")
          } else {
            MockResponse().setResponseCode(404)
          }
      }
    server.start()
    val container = appContainer()
    runBlocking { container.settingsStore.save(server.url("/").toString(), "test-api-key") }
    lateinit var navController: NavHostController
    val process = StateRestorationTester(composeRule)
    process.setContent {
      // View models end with the process, so they get an owner that isn't restored either.
      val owner = remember {
        object : ViewModelStoreOwner {
          override val viewModelStore = ViewModelStore()
        }
      }
      CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
        navController = rememberSwipeDismissableNavController()
        ImmichNavHost(container, navController)
      }
    }
    composeRule.runOnIdle { navController.navigate(ImmichRoutes.assetDetailFromTimeline("a2")) }
    waitForPhoto("a2")
    composeRule.onNodeWithContentDescription(nameOf("a2")).performTouchInput { swipeUp() }
    waitForPhoto("a1")
    composeRule.waitForIdle()

    library = listOf("a3") + library
    process.emulateSavedInstanceStateRestore()

    waitForPhoto("a1")
    composeRule.onNodeWithContentDescription(nameOf("a2")).assertDoesNotExist()
    server.shutdown()
  }

  @Test
  fun `an album opens under its name without asking the server for it again`() {
    val name = "Kes\u00e4 & talvi 50% / 2025?"
    val server = MockWebServer()
    server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse =
          when (request.path) {
            "/api/albums" ->
              MockResponse().setBody("""[{"id": "al1", "albumName": "$name", "assetCount": 1}]""")
            "/api/search/metadata" ->
              MockResponse()
                .setBody("""{"assets": {"items": [${photoJson("a1")}], "nextPage": null}}""")
            else -> MockResponse().setResponseCode(404)
          }
      }
    server.start()
    val container = appContainer()
    runBlocking { container.settingsStore.save(server.url("/").toString(), "test-api-key") }
    composeRule.setContent { ImmichNavHost(container, startDestination = ImmichRoutes.ALBUMS) }
    waitForText(name)

    composeRule.onNodeWithText(name).performClick()

    waitForPhoto("a1")
    composeRule.onNodeWithText(name).assertExists()
    server.shutdown()
  }

  private fun waitForPhoto(id: String) {
    composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
      composeRule.onAllNodesWithContentDescription(nameOf(id)).fetchSemanticsNodes().isNotEmpty()
    }
  }

  @Test
  fun `an explicit start destination opens straight to Settings`() {
    composeRule.setContent {
      ImmichNavHost(appContainer(), startDestination = ImmichRoutes.SETTINGS)
    }

    waitForText(string(R.string.settings_title))
  }

  @Test
  fun `signing in after the tile opened the settings leads to Home`() {
    val container = appContainer()
    composeRule.setContent { ImmichNavHost(container, startDestination = ImmichRoutes.SETTINGS) }
    waitForText(string(R.string.settings_title))
    composeRule.waitForIdle()

    runBlocking { container.settingsStore.save("http://localhost:1/", "test-api-key") }

    waitForText(string(R.string.home_latest_photo))
  }
}
