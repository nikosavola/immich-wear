package fi.nikosavola.immichwear.ui.timeline

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.wear.compose.material3.Text
import fi.nikosavola.immichwear.FakeImmich
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.WAIT_TIMEOUT_MS
import fi.nikosavola.immichwear.string
import fi.nikosavola.immichwear.ui.dateOf
import fi.nikosavola.immichwear.ui.nameOf
import fi.nikosavola.immichwear.waitForContentDescription
import fi.nikosavola.immichwear.waitForText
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

private const val SETTLE_STEP_MS = 50L
private const val CLICKED_MARKER = "clicked-marker"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TimelineScreenTest {
  @get:Rule val composeRule = createComposeRule()

  @get:Rule internal val immich = FakeImmich()

  @Composable
  private fun AllPhotos(viewModel: PagedAssetsViewModel, onAssetClick: (String) -> Unit = {}) =
    TimelineScreen(viewModel, until = null, onPickDay = {}, onAssetClick, onNavigateToSettings = {})

  private fun assetJson(id: String, type: String = "IMAGE") =
    """{"id": "$id", "type": "$type", "originalFileName": "$id.jpg",""" +
      """ "localDateTime": "${dateOf(id)}"}"""

  @Test
  fun `an empty timeline shows the empty-state message`() {
    immich.connect()
    immich.server.enqueue(MockResponse().setBody("""{"assets": {"items": [], "nextPage": null}}"""))
    val viewModel = PagedAssetsViewModel(immich.repository::timeline)

    composeRule.setContent {
      AllPhotos(viewModel)
    }

    composeRule.waitForText(string(R.string.timeline_empty))
  }

  @Test
  fun `a load failure on the first page shows an error with a retry button`() {
    immich.connect()
    immich.server.enqueue(MockResponse().setResponseCode(500))
    val viewModel = PagedAssetsViewModel(immich.repository::timeline)

    composeRule.setContent {
      AllPhotos(viewModel)
    }

    composeRule.waitForText(string(R.string.error_http, 500))
    assertTrue(
      composeRule
        .onAllNodesWithText(string(R.string.retry_button))
        .fetchSemanticsNodes()
        .isNotEmpty(),
    )
  }

  @Test
  fun `tapping a thumbnail invokes onAssetClick with its id`() {
    immich.connect()
    immich.server.enqueue(
      MockResponse()
        .setBody("""{"assets": {"items": [${assetJson("asset-1")}], "nextPage": null}}"""),
    )
    val viewModel = PagedAssetsViewModel(immich.repository::timeline)
    var clickedAssetId by mutableStateOf<String?>(null)

    composeRule.setContent {
      AllPhotos(viewModel, onAssetClick = { clickedAssetId = it })
      if (clickedAssetId != null) Text(text = CLICKED_MARKER)
    }
    composeRule.waitForContentDescription(nameOf("asset-1"))

    composeRule.onNodeWithContentDescription(nameOf("asset-1")).performClick()

    composeRule.waitForText(CLICKED_MARKER)
    assertTrue(clickedAssetId == "asset-1")
  }

  @Test
  fun `pulling the list down brings new photos`() {
    immich.connect()
    for (photos in listOf(listOf("asset-1"), listOf("asset-2", "asset-1"))) {
      val items = photos.joinToString { assetJson(it) }
      immich.server.enqueue(
        MockResponse().setBody("""{"assets": {"items": [$items], "nextPage": null}}"""),
      )
    }
    val viewModel = PagedAssetsViewModel(immich.repository::timeline)
    composeRule.setContent { AllPhotos(viewModel) }
    composeRule.waitForContentDescription(nameOf("asset-1"))

    composeRule.onRoot().performTouchInput { swipeDown(startY = height * 0.4f) }

    composeRule.waitForContentDescription(nameOf("asset-2"))
  }

  @Test
  fun `the next page loads without asking for it`() {
    immich.connect()
    immich.server.enqueue(
      MockResponse()
        .setBody("""{"assets": {"items": [${assetJson("asset-1")}], "nextPage": "2"}}"""),
    )
    immich.server.enqueue(
      MockResponse()
        .setBody("""{"assets": {"items": [${assetJson("asset-2")}], "nextPage": null}}"""),
    )
    val viewModel = PagedAssetsViewModel(immich.repository::timeline)

    composeRule.setContent {
      AllPhotos(viewModel)
    }

    composeRule.waitForContentDescription(nameOf("asset-2"))
  }

  @Test
  fun `more photos load only once scrolling comes near the last ones`() {
    immich.connect()
    val photosPerPage = 30
    immich.server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
          val body = request.body.readUtf8()
          val page = Regex(""""page":(\d+)""").find(body)?.groupValues?.get(1)?.toInt() ?: 1
          val items = List(photosPerPage) { assetJson("asset-${page * photosPerPage + it}") }
          return MockResponse()
            .setBody(
              """{"assets": {"items": [${items.joinToString()}], "nextPage": "${page + 1}"}}""",
            )
        }
      }
    val viewModel = PagedAssetsViewModel(immich.repository::timeline)
    composeRule.setContent {
      AllPhotos(viewModel)
    }

    fun waitForPhotos(count: Int) =
      composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
        composeRule.waitForIdle()
        val state = viewModel.uiState.value
        state is TimelineUiState.Loaded && state.items.size >= count && !state.isLoadingMore
      }

    waitForPhotos(photosPerPage)
    settle()
    assertEquals(1, immich.server.requestCount)

    composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(photosPerPage / GRID_COLUMNS)
    waitForPhotos(2 * photosPerPage)
    settle()
    assertEquals(2, immich.server.requestCount)
  }

  // Long enough for a request that shouldn't be made.
  private fun settle() {
    repeat(5) {
      composeRule.waitForIdle()
      Thread.sleep(SETTLE_STEP_MS)
    }
  }

  @Test
  fun `a failed next page keeps the photos and can be tried again`() {
    immich.connect()
    immich.server.enqueue(
      MockResponse()
        .setBody("""{"assets": {"items": [${assetJson("asset-1")}], "nextPage": "2"}}"""),
    )
    immich.server.enqueue(MockResponse().setResponseCode(503))
    val viewModel = PagedAssetsViewModel(immich.repository::timeline)

    composeRule.setContent {
      AllPhotos(viewModel)
    }
    composeRule.waitForText(string(R.string.timeline_load_more_failed))
    composeRule.waitForContentDescription(nameOf("asset-1"))
    assertEquals(2, immich.server.requestCount)

    immich.server.enqueue(
      MockResponse()
        .setBody("""{"assets": {"items": [${assetJson("asset-2")}], "nextPage": null}}"""),
    )
    composeRule.onNodeWithText(string(R.string.timeline_load_more_failed)).performClick()

    composeRule.waitForContentDescription(nameOf("asset-2"))
  }

  @Test
  fun `an offline fallback shows the cached-photos banner, and tapping it retries the fetch`() {
    immich.connect()
    immich.server.enqueue(
      MockResponse()
        .setBody("""{"assets": {"items": [${assetJson("asset-1")}], "nextPage": null}}"""),
    )
    runBlocking { immich.repository.timeline() } // populates the cache
    // A 500 (looksOffline treats 5xx like a transport failure - see ImmichRepository) rather than
    // disconnecting the socket or shutting the server down: those leave the client's retry/timeout
    // behavior to chase, whereas an HTTP error response is immediate and deterministic, and the
    // server stays alive to serve the retry below.
    immich.server.enqueue(MockResponse().setResponseCode(500))
    val viewModel = PagedAssetsViewModel(immich.repository::timeline)

    composeRule.setContent {
      AllPhotos(viewModel)
    }
    composeRule.waitForText(string(R.string.asset_grid_offline_cached))
    // The cached photo itself is still shown alongside the banner, not replaced by an error state.
    composeRule.waitForContentDescription(nameOf("asset-1"))

    immich.server.enqueue(
      MockResponse()
        .setBody(
          """{"assets": {"items": [${assetJson("asset-1")}, ${assetJson("asset-2")}],""" +
            """ "nextPage": null}}""",
        ),
    )
    composeRule.onNodeWithText(string(R.string.asset_grid_offline_cached)).performClick()

    // A fresh, non-cached fetch succeeded: the banner is gone and the new item is visible.
    composeRule.waitForContentDescription(nameOf("asset-2"))
    assertTrue(
      composeRule
        .onAllNodesWithText(string(R.string.asset_grid_offline_cached))
        .fetchSemanticsNodes()
        .isEmpty(),
    )
  }
}
