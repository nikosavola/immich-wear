package fi.nikosavola.immichwear.ui.home

import androidx.annotation.StringRes
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import fi.nikosavola.immichwear.FakeImmich
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.WAIT_TIMEOUT_MS
import fi.nikosavola.immichwear.string
import fi.nikosavola.immichwear.ui.dateOf
import fi.nikosavola.immichwear.ui.detail.formatTakenAt
import fi.nikosavola.immichwear.waitForContentDescription
import fi.nikosavola.immichwear.waitForText
import java.time.LocalDateTime
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

private const val SETTLE_MS = 300L
private const val NO_ASSETS_RESPONSE = """{"assets": {"items": [], "nextPage": null}}"""
private const val NO_MEMORIES_RESPONSE = "[]"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeScreenTest {
  @get:Rule val composeRule = createComposeRule()

  @get:Rule internal val immich = FakeImmich()

  private var opened by mutableStateOf<String?>(null)

  private val actions =
    HomeActions(
      onLatestPhoto = { opened = "latest" },
      onMemories = { opened = "memories" },
      onAllPhotos = { opened = "all" },
      onSearch = { opened = "search" },
      onAlbums = { opened = "albums" },
      onFavorites = { opened = "favorites" },
      onSettings = { opened = "settings" },
    )

  // Home fires the hero and memories requests concurrently, so arrival order is not fixed.
  private fun serveHome(heroBody: String, memoriesBody: String) {
    immich.server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse =
          when {
            request.path == "/api/search/metadata" -> MockResponse().setBody(heroBody)
            request.path?.startsWith("/api/memories") == true ->
              MockResponse().setBody(memoriesBody)
            else -> MockResponse().setResponseCode(404)
          }
      }
  }

  private fun showHome() {
    val viewModel = HomeViewModel(immich.settingsStore, immich.repository)
    composeRule.setContent { HomeScreen(viewModel, actions) }
  }

  // The big buttons have one spoken name for their icon and word.
  private fun assertOpens(@StringRes name: Int, destination: String) {
    composeRule.onNode(hasText(string(name)) or hasContentDescription(string(name))).performClick()
    composeRule.runOnIdle { assertEquals(destination, opened) }
  }

  @Test
  fun `not connected shows a prompt and a button to the settings`() {
    showHome()
    composeRule.waitForText(string(R.string.home_not_connected))
    assertOpens(R.string.settings_connect_button, "settings")
  }

  @Test
  fun `each row opens its screen`() {
    immich.connect()
    serveHome(heroBody = NO_ASSETS_RESPONSE, memoriesBody = NO_MEMORIES_RESPONSE)
    showHome()
    composeRule.waitForContentDescription(string(R.string.timeline_title))
    assertOpens(R.string.timeline_title, "all")
    assertOpens(R.string.search_title, "search")
    composeRule.onRoot().performTouchInput { swipeUp() }
    assertOpens(R.string.albums_title, "albums")
    assertOpens(R.string.favorites_title, "favorites")
    assertOpens(R.string.settings_title, "settings")
  }

  @Test
  fun `the newest photo opens from its card, which says when it was taken`() {
    immich.connect()
    serveHome(
      heroBody =
        """{"assets": {"items": [{"id": "a1", "type": "IMAGE",""" +
          """ "originalFileName": "a1.jpg", "isFavorite": false,""" +
          """ "localDateTime": "${dateOf("a1")}"}], "nextPage": null}}""",
      memoriesBody = NO_MEMORIES_RESPONSE,
    )
    showHome()
    composeRule.waitForText(
      formatTakenAt(ApplicationProvider.getApplicationContext(), dateOf("a1")),
    )
    assertOpens(R.string.home_latest_photo, "latest")
  }

  @Test
  fun `coming back after a while gets the newest photo, and coming back at once doesn't`() {
    immich.connect()
    serveHome(heroBody = NO_ASSETS_RESPONSE, memoriesBody = NO_MEMORIES_RESPONSE)
    var now = LocalDateTime.of(2026, 1, 1, 12, 0)
    val viewModel = HomeViewModel(immich.settingsStore, immich.repository) { now }
    val owner =
      object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
      }
    owner.lifecycle.currentState = Lifecycle.State.RESUMED
    composeRule.setContent {
      CompositionLocalProvider(LocalLifecycleOwner provides owner) {
        HomeScreen(viewModel, actions)
      }
    }

    fun leaveAndComeBack() {
      composeRule.runOnIdle {
        owner.lifecycle.currentState = Lifecycle.State.STARTED
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
      }
      composeRule.waitForIdle()
    }

    composeRule.waitForText(string(R.string.home_latest_photo))
    waitForRequests(2)

    leaveAndComeBack()
    Thread.sleep(SETTLE_MS)
    waitForRequests(2)

    now = now.plusMinutes(5)
    leaveAndComeBack()
    waitForRequests(3)
  }

  // The latest photo and the memories are a request each.
  private fun waitForRequests(count: Int) {
    composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
      // Answers resume on the main looper, which waitUntil alone doesn't run.
      composeRule.waitForIdle()
      immich.server.requestCount >= count
    }
    assertEquals(count, immich.server.requestCount)
  }

  @Test
  fun `an empty library opens the list, which explains itself`() {
    immich.connect()
    serveHome(heroBody = NO_ASSETS_RESPONSE, memoriesBody = NO_MEMORIES_RESPONSE)
    showHome()
    composeRule.waitForText(string(R.string.home_latest_photo))
    assertOpens(R.string.home_latest_photo, "all")
  }

  @Test
  fun `a memory of today opens from its card`() {
    immich.connect()
    serveHome(
      heroBody = NO_ASSETS_RESPONSE,
      memoriesBody =
        """[{"data": {"year": 2020}, "assets": [{"id": "m1", "type": "IMAGE",""" +
          """ "originalFileName": "m1.jpg", "isFavorite": false,""" +
          """ "localDateTime": "2020-01-01T00:00:00Z"}]}]""",
    )
    showHome()
    composeRule.waitForText(string(R.string.home_memory_title))
    assertOpens(R.string.home_memory_title, "memories")
  }

  @Test
  fun `connected with no memory today shows no Memories card`() {
    immich.connect()
    serveHome(heroBody = NO_ASSETS_RESPONSE, memoriesBody = NO_MEMORIES_RESPONSE)
    showHome()
    composeRule.waitForContentDescription(string(R.string.timeline_title))

    composeRule.onAllNodesWithText(string(R.string.home_memory_title)).assertCountEquals(0)
  }
}
