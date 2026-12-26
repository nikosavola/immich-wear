package fi.nikosavola.immichwear.ui.detail

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import fi.nikosavola.immichwear.data.FakeApiKeyCipher
import fi.nikosavola.immichwear.data.ImmichError
import fi.nikosavola.immichwear.data.ImmichRepository
import fi.nikosavola.immichwear.data.ImmichResult
import fi.nikosavola.immichwear.data.SettingsStore
import fi.nikosavola.immichwear.data.TimelinePage
import fi.nikosavola.immichwear.data.api.createImmichClients
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.data.api.dto.AssetTypeEnum
import fi.nikosavola.immichwear.ui.timeline.TimelineUiState
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val TIMEOUT_MS = 5_000L
private const val POLL_MS = 10L

@OptIn(ExperimentalCoroutinesApi::class)
class AssetDetailViewModelTest {
  @get:Rule val tempFolder = TemporaryFolder()

  private lateinit var server: MockWebServer
  private lateinit var repository: ImmichRepository
  private val viewModels = mutableListOf<AssetDetailViewModel>()

  // Held closed to keep GET /assets/a1 (the EXIF fetch) in flight for as long as a test needs.
  private val assetGate = CountDownLatch(1)
  private val assetRequestArrived = CountDownLatch(1)
  private val assetGets = AtomicInteger()

  // Open unless a test closes it to keep PUT /assets/a1 (the favorite) in flight.
  private var favoriteGate = CountDownLatch(0)
  private val favoriteRequestArrived = CountDownLatch(1)
  private var assetResponse = { MockResponse().setBody(exifJson(isFavorite = false)) }

  @Before
  fun setUp() {
    Dispatchers.setMain(Dispatchers.Unconfined)
    server = MockWebServer()
    server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse =
          when {
            request.method == "GET" && request.path == "/api/assets/a1" -> {
              assetGets.incrementAndGet()
              assetRequestArrived.countDown()
              assetGate.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)
              assetResponse()
            }
            request.method == "GET" && request.path == "/api/assets/a2" -> {
              MockResponse().setBody(exifJson(isFavorite = false).replace("a1", "a2"))
            }
            request.method == "PUT" && request.path == "/api/assets/a1" -> {
              favoriteRequestArrived.countDown()
              favoriteGate.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)
              MockResponse().setBody("")
            }
            else -> {
              MockResponse().setResponseCode(404)
            }
          }
      }
    server.start()
    val settingsStore =
      SettingsStore(
        PreferenceDataStoreFactory.create(
          produceFile = { tempFolder.newFile("settings.preferences_pb") },
        ),
        FakeApiKeyCipher(),
      )
    runBlocking { settingsStore.save(server.url("/").toString(), "test-api-key") }
    val clients =
      createImmichClients(
        apiKey = settingsStore.apiKeySupplier,
        serverBaseUrl = settingsStore.serverUrlSupplier,
      )
    repository = ImmichRepository(clients.api, settingsStore)
  }

  @After
  fun tearDown() {
    assetGate.countDown()
    favoriteGate.countDown()
    // A request that outlives its test resumes on a Main that is gone, and fails a later test.
    runBlocking { viewModels.forEach { it.viewModelScope.coroutineContext.job.cancelAndJoin() } }
    server.shutdown()
    Dispatchers.resetMain()
  }

  private fun exifJson(isFavorite: Boolean) =
    """{"id": "a1", "type": "IMAGE", "originalFileName": "a1.jpg", "isFavorite": $isFavorite,""" +
      """ "localDateTime": "2026-01-01T00:00:00Z", "exifInfo": {"make": "Fujifilm"}}"""

  private fun asset(id: String) =
    AssetDto(
      id = id,
      type = AssetTypeEnum.IMAGE,
      originalFileName = "$id.jpg",
      localDateTime = "2026-01-01T00:00:00Z",
    )

  private fun page(vararg ids: String) =
    ImmichResult.Success(TimelinePage(items = ids.map(::asset), nextPage = null))

  private fun viewModel(fetch: suspend (Int?) -> ImmichResult<TimelinePage> = { page("a1") }) =
    viewModelOf("a1", fetch)

  private fun viewModelOf(
    openedId: String,
    fetch: suspend (Int?) -> ImmichResult<TimelinePage>,
    shown: TimelineUiState.Loaded? = null,
    savedState: SavedStateHandle = SavedStateHandle(),
  ) = AssetDetailViewModel(repository, openedId, fetch, shown, savedState).also { viewModels += it }

  private suspend fun AssetDetailViewModel.awaitLoaded(
    predicate: (AssetDetailUiState.Loaded) -> Boolean = { true },
  ): AssetDetailUiState.Loaded =
    withTimeout(TIMEOUT_MS) {
      uiState.first { it is AssetDetailUiState.Loaded && predicate(it) }
        as AssetDetailUiState.Loaded
    }

  @Test
  fun `the EXIF fetch starts while the sibling list is still loading`() = runBlocking {
    val list = CompletableDeferred<ImmichResult<TimelinePage>>()
    val viewModel = viewModel { list.await() }

    assertTrue(assetRequestArrived.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))
    assertEquals(AssetDetailUiState.Loading, viewModel.uiState.value)

    list.complete(page("a1"))
    assetGate.countDown()
    assertEquals(
      "Fujifilm",
      viewModel.awaitLoaded { it.asset.exifInfo != null }.asset.exifInfo?.make,
    )
  }

  @Test
  fun `Loaded is shown without waiting for the EXIF fetch, which merges in later`() = runBlocking {
    val viewModel = viewModel()

    val early = viewModel.awaitLoaded()
    assertTrue(assetRequestArrived.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))
    assertNull(early.asset.exifInfo)

    assetGate.countDown()
    val merged = viewModel.awaitLoaded { it.asset.exifInfo != null }
    assertEquals("Fujifilm", merged.asset.exifInfo?.make)
    assertEquals(1, assetGets.get())
  }

  @Test
  fun `late EXIF merges into the opened asset by id after the user paged away`() = runBlocking {
    val viewModel = viewModel { page("a0", "a1", "a2") }
    viewModel.awaitLoaded()

    viewModel.onPageSettled(2).join()
    assetGate.countDown()

    val merged = viewModel.awaitLoaded { it.assets[1].exifInfo != null }
    assertEquals(2, merged.currentIndex)
    assertNull(merged.assets[0].exifInfo)
  }

  @Test
  fun `a photo that is swiped to gets its details too`() = runBlocking {
    assetGate.countDown()
    val viewModel = viewModel { page("a1", "a2") }
    viewModel.awaitLoaded()

    viewModel.onPageSettled(1).join()

    val state = viewModel.awaitLoaded { it.assets[1].exifInfo != null }
    assertEquals("a2", state.asset.id)
  }

  @Test
  fun `the viewer opens at any depth of the list it came from without fetching it again`() =
    runBlocking {
      val shown = TimelineUiState.Loaded(List(40) { asset("a$it") }, nextPage = 3)
      val viewModel = viewModelOf("a35", { error("fetched page $it") }, shown)

      val state = viewModel.awaitLoaded()

      assertEquals(35, state.currentIndex)
      assertEquals(40, state.assets.size)
      assertEquals(3, state.nextPage)
    }

  @Test
  fun `a failed next page is asked for again at the next photo`() = runBlocking {
    val pages = mutableListOf<Int?>()
    val shown = TimelineUiState.Loaded(List(3) { asset("a$it") }, nextPage = 2)
    val fetch: suspend (Int?) -> ImmichResult<TimelinePage> = {
      pages += it
      if (pages.size == 1) ImmichResult.Failure(ImmichError.Offline) else page("a7")
    }
    val viewModel = viewModelOf("a0", fetch, shown)
    viewModel.awaitLoaded()

    viewModel.onPageSettled(0).join()
    viewModel.onPageSettled(1).join()

    assertEquals(listOf<Int?>(2, 2), pages)
    assertEquals("a7", viewModel.awaitLoaded().assets.last().id)
  }

  @Test
  fun `a failed next page can be tried again without leaving the photo`() = runBlocking {
    val results = ArrayDeque(listOf(ImmichResult.Failure(ImmichError.Offline), page("a7")))
    val shown = TimelineUiState.Loaded(listOf(asset("a1")), nextPage = 2)
    val viewModel = viewModelOf("a1", { results.removeFirst() }, shown)

    viewModel.onPageSettled(0).join()
    assertTrue(viewModel.awaitLoaded().loadMoreFailed)
    viewModel.loadMore().join()

    val state = viewModel.awaitLoaded()
    assertFalse(state.loadMoreFailed)
    assertEquals(listOf("a1", "a7"), state.assets.map { it.id })
  }

  @Test
  fun `photos newer than the opened one go before it`() = runBlocking {
    val shown = TimelineUiState.Loaded(listOf(asset("a1")), nextPage = 1)
    val viewModel = viewModelOf("a1", { page("a3", "a1", "a0") }, shown)

    viewModel.onPageSettled(0).join()

    val state = viewModel.awaitLoaded()
    assertEquals(listOf("a3", "a1", "a0"), state.assets.map { it.id })
    assertEquals("a1", state.asset.id)
  }

  @Test
  fun `cached photos are followed by the live ones once the server answers`() = runBlocking {
    val results = ArrayDeque(listOf(page("a1", "a0").copy(fromCache = true), page("a3", "a1")))
    val shown = TimelineUiState.Loaded(listOf(asset("a1")), nextPage = 1)
    val viewModel = viewModelOf("a1", { results.removeFirst() }, shown)

    viewModel.onPageSettled(0).join()
    val cached = viewModel.awaitLoaded()
    assertEquals(listOf("a1", "a0"), cached.assets.map { it.id })
    assertTrue(cached.loadMoreFailed)
    viewModel.onPageSettled(1).join()

    val live = viewModel.awaitLoaded()
    assertEquals(listOf("a3", "a1", "a0"), live.assets.map { it.id })
    assertEquals("a0", live.asset.id)
    assertNull(live.nextPage)
  }

  @Test
  fun `older cached photos don't follow a photo that the cache lacks`() = runBlocking {
    val shown = TimelineUiState.Loaded(listOf(asset("a1")), nextPage = 1)
    val fetch: suspend (Int?) -> ImmichResult<TimelinePage> = { page("a0").copy(fromCache = true) }
    val viewModel = viewModelOf("a1", fetch, shown)

    viewModel.onPageSettled(0).join()

    val state = viewModel.awaitLoaded()
    assertEquals(listOf("a1"), state.assets.map { it.id })
    assertTrue(state.loadMoreFailed)
    assertEquals(1, state.nextPage)
  }

  @Test
  fun `a list opened from the cache asks the server for the rest`() = runBlocking {
    val shown = TimelineUiState.Loaded(listOf(asset("a1")), nextPage = null, isFromCache = true)
    val viewModel = viewModelOf("a1", { page("a1", "a0") }, shown)

    viewModel.onPageSettled(0).join()

    assertEquals(listOf("a1", "a0"), viewModel.awaitLoaded().assets.map { it.id })
  }

  @Test
  fun `the viewer comes back to the photo it was left at, not to its place`() = runBlocking {
    val savedState = SavedStateHandle()
    val before = viewModelOf("a1", { page("a1", "a2") }, savedState = savedState)
    before.awaitLoaded()
    before.onPageSettled(1).join()

    val newerPhotoFirst = page("a3", "a1", "a2")
    val after = viewModelOf("a1", { newerPhotoFirst }, savedState = savedState)

    assertEquals("a2", after.awaitLoaded().asset.id)
  }

  @Test
  fun `a photo opened again from the same list shows the favorite set before`() = runBlocking {
    val shown = TimelineUiState.Loaded(listOf(asset("a1")), nextPage = null)
    val noPages: suspend (Int?) -> ImmichResult<TimelinePage> = { error("fetched page $it") }
    val first = viewModelOf("a1", noPages, shown)
    first.toggleFavorite().join()

    val second = viewModelOf("a1", noPages, shown)

    assertTrue(second.awaitLoaded().asset.isFavorite)
  }

  @Test
  fun `a favorite is still set when the viewer closes right after the tap`() = runBlocking {
    favoriteGate = CountDownLatch(1)
    val viewModel = viewModel()
    viewModel.awaitLoaded()

    viewModel.toggleFavorite()
    assertTrue(favoriteRequestArrived.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))
    viewModel.viewModelScope.cancel()
    favoriteGate.countDown()

    withTimeout(TIMEOUT_MS) {
      while (!repository.withFavoriteChange(asset("a1")).isFavorite) delay(POLL_MS)
    }
  }

  @Test
  fun `photos that moved up when a favorite was removed are not skipped`() = runBlocking {
    val favorites = listOf(asset("a1").copy(isFavorite = true), asset("a2"))
    val pages = mapOf(1 to page("a2", "a3"), 2 to page("a4"))
    val shown = TimelineUiState.Loaded(favorites, nextPage = 2)
    val viewModel = viewModelOf("a1", { pages.getValue(it!!) }, shown)

    viewModel.toggleFavorite().join()
    viewModel.onPageSettled(1).join()

    assertEquals(listOf("a1", "a2", "a3", "a4"), viewModel.awaitLoaded().assets.map { it.id })
  }

  @Test
  fun `a favorite toggled before EXIF arrives is not reverted by it`() = runBlocking {
    val viewModel = viewModel()
    viewModel.awaitLoaded()

    viewModel.toggleFavorite().join()
    assertTrue(viewModel.awaitLoaded().asset.isFavorite)

    assetGate.countDown() // the late GET still says isFavorite = false
    val merged = viewModel.awaitLoaded { it.asset.exifInfo != null }
    assertTrue(merged.asset.isFavorite)
  }

  @Test
  fun `a failed EXIF fetch keeps the plain list entry`() = runBlocking {
    assetResponse = { MockResponse().setResponseCode(500) }
    val viewModel = viewModel()
    viewModel.awaitLoaded()

    assetGate.countDown()
    withTimeout(TIMEOUT_MS) { viewModel.load().join() }

    val state = viewModel.awaitLoaded()
    assertNull(state.asset.exifInfo)
    assertEquals(listOf("a1"), state.assets.map { it.id })
  }

  @Test
  fun `an asset missing from the list falls back to the single fetch without requesting it twice`() =
    runBlocking {
      assetGate.countDown()
      val viewModel = viewModel { page("other") }

      val state = viewModel.awaitLoaded()

      assertEquals(listOf("a1"), state.assets.map { it.id })
      assertEquals("Fujifilm", state.asset.exifInfo?.make)
      assertEquals(1, assetGets.get())
    }

  @Test
  fun `a failed single fetch with no usable list is an error`() = runBlocking {
    assetGate.countDown()
    assetResponse = { MockResponse().setResponseCode(500) }
    val viewModel = viewModel { ImmichResult.Failure(ImmichError.NotConfigured) }

    val state =
      withTimeout(TIMEOUT_MS) { viewModel.uiState.first { it is AssetDetailUiState.Error } }

    assertTrue(state is AssetDetailUiState.Error)
  }
}
