package fi.nikosavola.immichwear.ui.navigation

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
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
import fi.nikosavola.immichwear.API_KEY
import fi.nikosavola.immichwear.FakeImmich
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.WAIT_TIMEOUT_MS
import fi.nikosavola.immichwear.data.FakeApiKeyCipher
import fi.nikosavola.immichwear.di.AppContainer
import fi.nikosavola.immichwear.string
import fi.nikosavola.immichwear.ui.dateOf
import fi.nikosavola.immichwear.ui.nameOf
import fi.nikosavola.immichwear.waitForContentDescription
import fi.nikosavola.immichwear.waitForText
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

// Covers only the startDestination override MainActivity threads through from the tile's
// signed-out click extra (see TileLayoutsTest) - the rest of the nav graph's routes are exercised
// end-to-end by EndToEndFlowTest and the individual screen tests.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavGraphTest {
  @get:Rule val composeRule = createComposeRule()

  @get:Rule internal val immich = FakeImmich()

  private fun appContainer(): AppContainer =
    AppContainer(ApplicationProvider.getApplicationContext(), apiKeyCipher = FakeApiKeyCipher())

  @Test
  fun `defaults to Home`() {
    composeRule.setContent { ImmichNavHost(appContainer()) }

    composeRule.waitForText(string(R.string.home_not_connected))
  }

  private fun photoJson(id: String) =
    """{"id": "$id", "type": "IMAGE", "originalFileName": "$id.jpg", "isFavorite": false,""" +
      """ "localDateTime": "${dateOf(id)}"}"""

  @Test
  fun `the viewer comes back to the same photo after the process was recreated`() {
    var library = listOf("a2", "a1")
    immich.server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse =
          if (request.path == "/api/search/metadata") {
            val items = library.joinToString(transform = ::photoJson)
            MockResponse().setBody("""{"assets": {"items": [$items], "nextPage": null}}""")
          } else {
            MockResponse().setResponseCode(404)
          }
      }
    val container = appContainer()
    runBlocking { container.settingsStore.save(immich.url, API_KEY) }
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
    composeRule.waitForContentDescription(nameOf("a2"))
    composeRule.onNodeWithContentDescription(nameOf("a2")).performTouchInput { swipeUp() }
    composeRule.waitForContentDescription(nameOf("a1"))
    composeRule.waitForIdle()

    library = listOf("a3") + library
    process.emulateSavedInstanceStateRestore()

    composeRule.waitForContentDescription(nameOf("a1"))
    composeRule.onNodeWithContentDescription(nameOf("a2")).assertDoesNotExist()
  }

  // As after the process was recreated, when the list that was open is gone.
  @Test
  fun `the viewer pages through the photos until the day that was picked`() {
    val searches = CopyOnWriteArrayList<String>()
    immich.server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse =
          if (request.path == "/api/search/metadata") {
            searches += request.body.readUtf8()
            val items = listOf("a2", "a1").joinToString(transform = ::photoJson)
            MockResponse().setBody("""{"assets": {"items": [$items], "nextPage": null}}""")
          } else {
            MockResponse().setResponseCode(404)
          }
      }
    val container = appContainer()
    runBlocking { container.settingsStore.save(immich.url, API_KEY) }
    lateinit var navController: NavHostController
    composeRule.setContent {
      navController = rememberSwipeDismissableNavController()
      ImmichNavHost(container, navController)
    }
    composeRule.runOnIdle {
      searches.clear()
      navController.navigate(
        ImmichRoutes.assetDetailFromTimeline("a2", until = LocalDate.of(2024, 6, 3)),
      )
    }

    composeRule.waitForContentDescription(nameOf("a2"))
    composeRule.waitUntil { searches.any { """"takenBefore":"2024-06-0""" in it } }
  }

  @Test
  fun `the photos of the last account go away when the phone signs in to another`() {
    immich.server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse =
          if (request.path == "/api/search/metadata") {
            val photo = photoJson(if (request.getHeader("x-api-key") == API_KEY) "a1" else "b1")
            MockResponse().setBody("""{"assets": {"items": [$photo], "nextPage": null}}""")
          } else {
            MockResponse().setResponseCode(404)
          }
      }
    val container = appContainer()
    runBlocking { container.settingsStore.save(immich.url, API_KEY) }
    lateinit var navController: NavHostController
    composeRule.setContent {
      navController = rememberSwipeDismissableNavController()
      ImmichNavHost(container, navController)
    }
    composeRule.runOnIdle { navController.navigate(ImmichRoutes.TIMELINE) }
    composeRule.waitForContentDescription(nameOf("a1"))

    runBlocking { container.settingsStore.save(immich.url, "another key") }

    composeRule.waitUntil { navController.currentDestination?.route == ImmichRoutes.HOME }
    composeRule.waitUntil {
      composeRule.onAllNodesWithContentDescription(nameOf("a1")).fetchSemanticsNodes().isEmpty()
    }
  }

  // Opens the photo "a1" as the result of a search for [words], and returns the requests.
  private fun search(words: String, open: (NavHostController) -> Unit): List<String> {
    val searches = CopyOnWriteArrayList<String>()
    immich.server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse =
          if (request.path == "/api/search/smart") {
            searches += request.body.readUtf8()
            MockResponse()
              .setBody("""{"assets": {"items": [${photoJson("a1")}], "nextPage": null}}""")
          } else {
            MockResponse().setResponseCode(404)
          }
      }
    val container = appContainer()
    runBlocking { container.settingsStore.save(immich.url, API_KEY) }
    lateinit var navController: NavHostController
    composeRule.setContent {
      navController = rememberSwipeDismissableNavController()
      ImmichNavHost(container, navController)
    }

    composeRule.runOnIdle { navController.navigate(SearchRoutes.results(words)) }
    composeRule.waitForContentDescription(nameOf("a1"))
    composeRule.onNodeWithText(words).assertExists()
    open(navController)
    composeRule.waitUntil(WAIT_TIMEOUT_MS) {
      composeRule.waitForIdle()
      navController.currentDestination?.route != SearchRoutes.PATTERN
    }
    composeRule.waitForContentDescription(nameOf("a1"))
    return searches
  }

  @Test
  fun `a search and the viewer after it ask for the words as they were said`() {
    val words = "Kes\u00e4 & talvi 50% / 2025?"
    // As after the process was recreated, without the photos of the search.
    val searches = search(words) { it.navigate(SearchRoutes.assetDetail(words, "a1")) }

    assertEquals(2, searches.size)
    assertTrue("$searches", searches.all { """"query":"$words"""" in it })
  }

  @Test
  fun `a photo that was found opens without searching again`() {
    val searches =
      search("beach") { composeRule.onNodeWithContentDescription(nameOf("a1")).performClick() }

    assertEquals(1, searches.size)
  }

  @Test
  fun `the lists under the settings also go away when the phone signs in to another`() {
    val container = appContainer()
    runBlocking { container.settingsStore.save(immich.url, API_KEY) }
    lateinit var navController: NavHostController
    composeRule.setContent {
      navController = rememberSwipeDismissableNavController()
      ImmichNavHost(container, navController)
    }
    composeRule.runOnIdle {
      navController.navigate(ImmichRoutes.ALBUMS)
      navController.navigate(ImmichRoutes.SETTINGS)
    }

    runBlocking { container.settingsStore.save(immich.url, "another key") }

    composeRule.waitUntil {
      navController.previousBackStackEntry?.destination?.route == ImmichRoutes.HOME
    }
    assertEquals(ImmichRoutes.SETTINGS, navController.currentDestination?.route)
  }

  @Test
  fun `an album opens under its name without asking the server for it again`() {
    val name = "Kes\u00e4 & talvi 50% / 2025?"
    immich.server.dispatcher =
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
    val container = appContainer()
    runBlocking { container.settingsStore.save(immich.url, API_KEY) }
    composeRule.setContent { ImmichNavHost(container, startDestination = ImmichRoutes.ALBUMS) }
    composeRule.waitForText(name)

    composeRule.onNodeWithText(name).performClick()

    composeRule.waitForContentDescription(nameOf("a1"))
    composeRule.onNodeWithText(name).assertExists()
  }

  @Test
  fun `an explicit start destination opens straight to Settings`() {
    composeRule.setContent {
      ImmichNavHost(appContainer(), startDestination = ImmichRoutes.SETTINGS)
    }

    composeRule.waitForText(string(R.string.settings_title))
  }

  @Test
  fun `signing in after the tile opened the settings leads to Home`() {
    val container = appContainer()
    composeRule.setContent { ImmichNavHost(container, startDestination = ImmichRoutes.SETTINGS) }
    composeRule.waitForText(string(R.string.settings_title))
    composeRule.waitForIdle()

    runBlocking { container.settingsStore.save("http://localhost:1/", "test-api-key") }

    composeRule.waitForText(string(R.string.home_latest_photo))
  }
}
