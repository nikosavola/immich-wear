package fi.nikosavola.immichwear.ui.detail

import android.content.Context
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.percentOffset
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performRotaryScrollInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.data.FakeApiKeyCipher
import fi.nikosavola.immichwear.data.ImmichError
import fi.nikosavola.immichwear.data.ImmichRepository
import fi.nikosavola.immichwear.data.ImmichResult
import fi.nikosavola.immichwear.data.SettingsStore
import fi.nikosavola.immichwear.data.TimelinePage
import fi.nikosavola.immichwear.data.api.AssetThumbnailSize
import fi.nikosavola.immichwear.data.api.createImmichClients
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.data.api.dto.AssetTypeEnum
import fi.nikosavola.immichwear.data.api.thumbnailUrl
import fi.nikosavola.immichwear.ui.dateOf
import fi.nikosavola.immichwear.ui.nameOf
import fi.nikosavola.immichwear.ui.timeline.TimelineUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

private const val API_KEY = "test-api-key"
private const val WAIT_TIMEOUT_MS = 5_000L

// A fetchPage fake that returns no siblings, forcing AssetDetailViewModel to fall back to fetching
// just the single requested asset - the scenario for tests unrelated to next/previous paging.
private val noSiblings: suspend (Int?) -> ImmichResult<TimelinePage> = {
  ImmichResult.Success(TimelinePage(items = emptyList(), nextPage = null))
}

@OptIn(DelicateCoilApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AssetDetailScreenTest {
  @get:Rule val composeRule = createComposeRule()

  @get:Rule val tempFolder = TemporaryFolder()

  private lateinit var server: MockWebServer
  private lateinit var settingsStore: SettingsStore
  private lateinit var repository: ImmichRepository
  private val imageFetcher = RecordingFetcherFactory()

  @Before
  fun setUp() {
    // Keeps image loads off the network and lets tests see which URLs Coil asked for.
    SingletonImageLoader.setUnsafe(
      ImageLoader.Builder(ApplicationProvider.getApplicationContext<Context>())
        .components { add(imageFetcher) }
        .build(),
    )
    server = MockWebServer()
    server.start()
    settingsStore =
      SettingsStore(
        PreferenceDataStoreFactory.create(
          produceFile = { tempFolder.newFile("settings.preferences_pb") },
        ),
        FakeApiKeyCipher(),
      )
    runBlocking { settingsStore.save(server.url("/").toString(), API_KEY) }
    val clients =
      createImmichClients(
        apiKey = settingsStore.apiKeySupplier,
        serverBaseUrl = settingsStore.serverUrlSupplier,
      )
    repository = ImmichRepository(clients.api, settingsStore)
  }

  @After
  fun tearDown() {
    SingletonImageLoader.reset()
    server.shutdown()
  }

  private fun string(@StringRes resId: Int): String =
    ApplicationProvider.getApplicationContext<Context>().getString(resId)

  private fun waitForText(text: String) {
    composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
      composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }
  }

  private fun waitForContentDescription(description: String) {
    composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
      composeRule.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()
    }
  }

  private fun assetJson(isFavorite: Boolean = false, type: String = "IMAGE") =
    """{"id": "a1", "type": "$type", "originalFileName": "a1.jpg", "isFavorite": $isFavorite,""" +
      """ "localDateTime": "2026-01-01T00:00:00Z"}"""

  private fun asset(id: String) =
    AssetDto(
      id = id,
      type = AssetTypeEnum.IMAGE,
      originalFileName = "$id.jpg",
      localDateTime = dateOf(id),
    )

  @Test
  fun `swiping left over the photo reveals the details panel with the favorite toggle`() {
    server.enqueue(MockResponse().setBody(assetJson(isFavorite = false)))
    server.enqueue(MockResponse().setBody(""))
    val viewModel = AssetDetailViewModel(repository, "a1", noSiblings)

    composeRule.setContent { AssetDetailScreen(viewModel = viewModel, onNavigateToSettings = {}) }
    waitForContentDescription(nameOf("a1"))

    composeRule.onNodeWithContentDescription(nameOf("a1")).performTouchInput { swipeLeft() }
    waitForText(string(R.string.photo_add_favorite))

    composeRule.onNodeWithText(string(R.string.photo_add_favorite)).performClick()

    waitForText(string(R.string.photo_remove_favorite))
    server.takeRequest() // GET /assets/a1
    val putRequest = server.takeRequest()
    assertEquals("PUT", putRequest.method)
    assertEquals("""{"isFavorite":true}""", putRequest.body.readUtf8())
  }

  @Test
  fun `a video asset shows the unsupported-playback message`() {
    server.enqueue(MockResponse().setBody(assetJson(type = "VIDEO")))
    val viewModel = AssetDetailViewModel(repository, "a1", noSiblings)

    composeRule.setContent { AssetDetailScreen(viewModel = viewModel, onNavigateToSettings = {}) }

    waitForText(string(R.string.asset_detail_video_unsupported))
  }

  @Test
  fun `a load failure shows an error with a go-to-settings option`() {
    server.enqueue(MockResponse().setResponseCode(401))
    val viewModel = AssetDetailViewModel(repository, "a1", noSiblings)

    composeRule.setContent { AssetDetailScreen(viewModel = viewModel, onNavigateToSettings = {}) }

    waitForText(string(R.string.error_unauthorized))
  }

  @Test
  fun `swiping up moves to the next sibling asset`() {
    val fetch: suspend (Int?) -> ImmichResult<TimelinePage> = {
      ImmichResult.Success(TimelinePage(items = listOf(asset("a1"), asset("a2")), nextPage = null))
    }
    server.enqueue(MockResponse().setBody(assetJson())) // exif-enrichment GET for the found asset
    val viewModel = AssetDetailViewModel(repository, "a1", fetch)

    composeRule.setContent { AssetDetailScreen(viewModel = viewModel, onNavigateToSettings = {}) }
    waitForContentDescription(nameOf("a1"))

    composeRule.onNodeWithContentDescription(nameOf("a1")).performTouchInput { swipeUp() }

    waitForContentDescription(nameOf("a2"))
  }

  @Test
  fun `swiping down at the first asset stays on it`() {
    val fetch: suspend (Int?) -> ImmichResult<TimelinePage> = {
      ImmichResult.Success(TimelinePage(items = listOf(asset("a1"), asset("a2")), nextPage = null))
    }
    server.enqueue(MockResponse().setBody(assetJson())) // exif-enrichment GET for the found asset
    val viewModel = AssetDetailViewModel(repository, "a1", fetch)

    composeRule.setContent { AssetDetailScreen(viewModel = viewModel, onNavigateToSettings = {}) }
    waitForContentDescription(nameOf("a1"))

    composeRule.onNodeWithContentDescription(nameOf("a1")).performTouchInput { swipeDown() }

    waitForContentDescription(nameOf("a1"))
  }

  @Test
  fun `opening an asset found among its siblings still enriches it with EXIF details`() {
    // The search/metadata response used to locate siblings never carries exifInfo - only the
    // single-asset GET this enqueues does. Regression test for that enrichment fetch.
    val fetch: suspend (Int?) -> ImmichResult<TimelinePage> = {
      ImmichResult.Success(TimelinePage(items = listOf(asset("a1")), nextPage = null))
    }
    server.enqueue(
      MockResponse()
        .setBody(
          """{"id": "a1", "type": "IMAGE", "originalFileName": "a1.jpg", "isFavorite": false,""" +
            """ "localDateTime": "2026-01-01T00:00:00Z",""" +
            """ "exifInfo": {"make": "Fujifilm", "model": "X-T5"}}""",
        ),
    )
    val viewModel = AssetDetailViewModel(repository, "a1", fetch)

    composeRule.setContent { AssetDetailScreen(viewModel = viewModel, onNavigateToSettings = {}) }
    waitForContentDescription(nameOf("a1"))

    composeRule.onNodeWithContentDescription(nameOf("a1")).performTouchInput { swipeLeft() }

    waitForText("Fujifilm X-T5")
  }

  @Test
  fun `an asset missing from the first page falls back to fetching it directly, without paging further`() {
    var fetchCalls = 0
    val fetch: suspend (Int?) -> ImmichResult<TimelinePage> = {
      fetchCalls++
      ImmichResult.Success(TimelinePage(items = listOf(asset("other")), nextPage = 2))
    }
    server.enqueue(MockResponse().setBody(assetJson())) // the single-asset fallback fetch
    val viewModel = AssetDetailViewModel(repository, "a1", fetch)

    composeRule.setContent { AssetDetailScreen(viewModel = viewModel, onNavigateToSettings = {}) }
    waitForContentDescription(nameOf("a1"))

    assertEquals(1, fetchCalls)
  }

  @Test
  fun `double-tapping the photo zooms in, and double-tapping again zooms back out`() {
    val fetch: suspend (Int?) -> ImmichResult<TimelinePage> = {
      ImmichResult.Success(TimelinePage(items = listOf(asset("a1"), asset("a2")), nextPage = null))
    }
    server.enqueue(MockResponse().setBody(assetJson())) // exif-enrichment GET for the found asset
    val viewModel = AssetDetailViewModel(repository, "a1", fetch)

    composeRule.setContent { AssetDetailScreen(viewModel = viewModel, onNavigateToSettings = {}) }
    waitForContentDescription(nameOf("a1"))

    // Zoomed in: a single-finger swipe up should pan the photo, not advance to the next one.
    composeRule.onNodeWithContentDescription(nameOf("a1")).performTouchInput { doubleClick() }
    composeRule.onNodeWithContentDescription(nameOf("a1")).performTouchInput { swipeUp() }
    waitForContentDescription(nameOf("a1"))

    // Double-tapping again zooms back to 1x, so the same swipe now advances to the next photo.
    composeRule.onNodeWithContentDescription(nameOf("a1")).performTouchInput { doubleClick() }
    composeRule.onNodeWithContentDescription(nameOf("a1")).performTouchInput { swipeUp() }
    waitForContentDescription(nameOf("a2"))
  }

  @Test
  fun `pinching to zoom in consumes a following swipe as pan, not next-photo navigation`() {
    val fetch: suspend (Int?) -> ImmichResult<TimelinePage> = {
      ImmichResult.Success(TimelinePage(items = listOf(asset("a1"), asset("a2")), nextPage = null))
    }
    server.enqueue(MockResponse().setBody(assetJson())) // exif-enrichment GET for the found asset
    val viewModel = AssetDetailViewModel(repository, "a1", fetch)

    composeRule.setContent { AssetDetailScreen(viewModel = viewModel, onNavigateToSettings = {}) }
    waitForContentDescription(nameOf("a1"))

    // Two-finger pinch-out: start close together at the center, spread apart to zoom in.
    composeRule.onNodeWithContentDescription(nameOf("a1")).performTouchInput {
      pinch(
        start0 = center - Offset(20f, 0f),
        end0 = center - Offset(150f, 0f),
        start1 = center + Offset(20f, 0f),
        end1 = center + Offset(150f, 0f),
      )
    }

    // Now zoomed in: a single-finger swipe up should pan the photo, not advance to the next one.
    composeRule.onNodeWithContentDescription(nameOf("a1")).performTouchInput { swipeUp() }

    waitForContentDescription(nameOf("a1"))
  }

  private fun showPhotos(vararg ids: String): AssetDetailViewModel {
    val viewModel = viewModelFor(*ids.map(::asset).toTypedArray())
    composeRule.setContent { AssetDetailScreen(viewModel = viewModel, onNavigateToSettings = {}) }
    waitForContentDescription(nameOf("a1"))
    return viewModel
  }

  @Test
  fun `a zoomed photo is loaded in full size, and only then`() {
    showPhotos("a1")
    val preview = thumbnailUrl("a1", AssetThumbnailSize.PREVIEW)
    composeRule.waitUntil(WAIT_TIMEOUT_MS) { preview in imageFetcher.urls }
    composeRule.waitForIdle()
    assertEquals(emptyList<String>(), imageFetcher.originalSizes)

    composeRule.onNodeWithContentDescription(nameOf("a1")).performTouchInput { doubleClick() }

    composeRule.waitUntil(WAIT_TIMEOUT_MS) { preview in imageFetcher.originalSizes }
  }

  @Test
  fun `a zoomed photo can't be dragged off the screen`() {
    showPhotos("a1")
    val photo = composeRule.onNodeWithContentDescription(nameOf("a1"))
    val screen = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
    photo.performTouchInput { doubleClick() }

    repeat(6) { composeRule.onRoot().performTouchInput { swipeLeft() } }

    assertEquals(screen, photo.fetchSemanticsNode().boundsInRoot)
  }

  @Test
  fun `double-tapping zooms in on what was tapped`() {
    showPhotos("a1")
    val photo = composeRule.onNodeWithContentDescription(nameOf("a1"))
    var tapped = Offset.Zero

    photo.performTouchInput {
      tapped = percentOffset(0.2f, 0.3f)
      doubleClick(tapped)
    }

    val shownAt = photo.fetchSemanticsNode().layoutInfo.coordinates.localToRoot(tapped)
    assertEquals(0f, (shownAt - tapped).getDistance(), 1f)
  }

  @Test
  fun `dragging a zoomed photo to the left does not open its details`() {
    showPhotos("a1")

    composeRule.onNodeWithContentDescription(nameOf("a1")).performTouchInput { doubleClick() }
    composeRule.onNodeWithContentDescription(nameOf("a1")).performTouchInput { swipeLeft() }
    composeRule.waitForIdle()

    composeRule.onNodeWithText(string(R.string.photo_add_favorite)).assertDoesNotExist()
  }

  @Test
  fun `the crown still turns the page after a swipe to the details that was let go early`() {
    val viewModel = showPhotos("a1", "a2")

    composeRule.onNodeWithContentDescription(nameOf("a1")).performTouchInput {
      swipeLeft(startX = centerX, endX = centerX - width * 0.3f, durationMillis = 500)
    }
    composeRule.waitForIdle()
    @OptIn(ExperimentalTestApi::class)
    composeRule.onRoot().performRotaryScrollInput { rotateToScrollVertically(height.toFloat()) }

    composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
      composeRule.waitForIdle()
      (viewModel.uiState.value as AssetDetailUiState.Loaded).asset.id == "a2"
    }
  }

  @Test
  fun `the back button closes the details and stays on the photo`() {
    lateinit var back: OnBackPressedDispatcher
    val viewModel = viewModelFor(asset("a1"))
    composeRule.setContent {
      back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
      AssetDetailScreen(viewModel = viewModel, onNavigateToSettings = {})
    }
    waitForContentDescription(nameOf("a1"))
    composeRule.onNodeWithContentDescription(nameOf("a1")).performTouchInput { swipeLeft() }
    waitForText(string(R.string.photo_add_favorite))

    composeRule.runOnIdle { back.onBackPressed() }
    composeRule.waitForIdle()

    composeRule.onNodeWithText(string(R.string.photo_add_favorite)).assertDoesNotExist()
    composeRule.onNodeWithContentDescription(nameOf("a1")).assertExists()
  }

  // Opens a1 alone, with a list still to come.
  private fun showFirstPhoto(fetch: suspend (Int?) -> ImmichResult<TimelinePage>) {
    val shown = TimelineUiState.Loaded(listOf(asset("a1")), nextPage = 1)
    server.enqueue(MockResponse().setBody(assetJson()))
    val viewModel = AssetDetailViewModel(repository, "a1", fetch, shown)
    composeRule.setContent { AssetDetailScreen(viewModel = viewModel, onNavigateToSettings = {}) }
    waitForContentDescription(nameOf("a1"))
  }

  @Test
  fun `a list that failed to load can be asked for again, and goes on after the photo`() {
    var result: ImmichResult<TimelinePage> = ImmichResult.Failure(ImmichError.Offline)
    showFirstPhoto { result }
    composeRule.onNodeWithContentDescription(nameOf("a1")).performTouchInput { swipeUp() }
    waitForText(string(R.string.timeline_load_more_failed))

    result = ImmichResult.Success(TimelinePage(listOf(asset("a3"), asset("a1"), asset("a2")), null))
    composeRule.onNodeWithText(string(R.string.timeline_load_more_failed)).performClick()
    waitForContentDescription(nameOf("a2"))
    server.enqueue(MockResponse().setBody(""))
    composeRule.onNodeWithContentDescription(string(R.string.photo_add_favorite)).performClick()
    composeRule.waitForIdle()

    val favorite = generateSequence { server.takeRequest() }.first { it.method == "PUT" }
    assertEquals("/api/assets/a2", favorite.path)
  }

  @Test
  fun `newer photos that arrive while the details are open leave them on the same photo`() {
    val page = CompletableDeferred<ImmichResult<TimelinePage>>()
    showFirstPhoto { page.await() }
    composeRule.onNodeWithContentDescription(nameOf("a1")).performTouchInput { swipeLeft() }
    val date = formatTakenAt(ApplicationProvider.getApplicationContext(), dateOf("a1"))
    waitForText(date)

    page.complete(ImmichResult.Success(TimelinePage(listOf(asset("a3"), asset("a1")), null)))
    composeRule.waitForIdle()

    composeRule.onNodeWithText(date).assertExists()
    composeRule.onNodeWithText(string(R.string.photo_add_favorite)).assertExists()
  }

  private fun previewUrl(id: String) = thumbnailUrl(id, AssetThumbnailSize.PREVIEW)

  private fun waitForFetch(url: String) {
    composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
      composeRule.waitForIdle()
      url in imageFetcher.urls
    }
  }

  private fun viewModelFor(vararg siblings: AssetDto): AssetDetailViewModel {
    val fetch: suspend (Int?) -> ImmichResult<TimelinePage> = {
      ImmichResult.Success(TimelinePage(items = siblings.toList(), nextPage = null))
    }
    server.enqueue(MockResponse().setBody(assetJson())) // exif-enrichment GET for the found asset
    return AssetDetailViewModel(repository, "a1", fetch)
  }

  @Test
  fun `once the current preview is in, only the next asset's preview is prefetched`() {
    val viewModel = viewModelFor(asset("a1"), asset("a2"), asset("a3"))

    composeRule.setContent { AssetDetailScreen(viewModel = viewModel, onNavigateToSettings = {}) }
    waitForFetch(previewUrl("a2"))
    composeRule.waitForIdle()

    assertEquals(listOf(previewUrl("a1"), previewUrl("a2")), imageFetcher.urls)
  }

  @Test
  fun `the next preview is not requested while the current one is still loading`() {
    val gate = CompletableDeferred<Unit>()
    imageFetcher.gates[previewUrl("a1")] = gate
    val viewModel = viewModelFor(asset("a1"), asset("a2"))

    composeRule.setContent { AssetDetailScreen(viewModel = viewModel, onNavigateToSettings = {}) }
    waitForFetch(previewUrl("a1"))
    composeRule.waitForIdle()
    assertFalse(previewUrl("a2") in imageFetcher.urls)

    gate.complete(Unit)
    waitForFetch(previewUrl("a2"))
  }

  @Test
  fun `a following video is not prefetched`() {
    val video = asset("a2").copy(type = AssetTypeEnum.VIDEO)
    val viewModel = viewModelFor(asset("a1"), video)

    composeRule.setContent { AssetDetailScreen(viewModel = viewModel, onNavigateToSettings = {}) }
    waitForFetch(previewUrl("a1"))
    composeRule.waitForIdle()

    assertTrue(previewUrl("a2") !in imageFetcher.urls)
  }

  @Test
  fun `swiping on prefetches the preview after the newly settled page`() {
    val viewModel = viewModelFor(asset("a1"), asset("a2"), asset("a3"))

    composeRule.setContent { AssetDetailScreen(viewModel = viewModel, onNavigateToSettings = {}) }
    waitForFetch(previewUrl("a2"))
    composeRule.onNodeWithContentDescription(nameOf("a1")).performTouchInput { swipeUp() }

    waitForFetch(previewUrl("a3"))
  }
}
