package fi.nikosavola.immichwear.ui.home

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import fi.nikosavola.immichwear.data.FakeApiKeyCipher
import fi.nikosavola.immichwear.data.FileAssetCache
import fi.nikosavola.immichwear.data.ImmichRepository
import fi.nikosavola.immichwear.data.SettingsStore
import fi.nikosavola.immichwear.data.api.createImmichClients
import java.time.LocalDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val TIMEOUT_MS = 5_000L
private const val SETTLE_MS = 300L

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class HomeViewModelTest {
  @get:Rule val tempFolder = TemporaryFolder()

  private lateinit var server: MockWebServer
  private lateinit var settingsStore: SettingsStore
  private lateinit var repository: ImmichRepository

  // Opened by the test to let the gated memories responses through.
  private val memoriesGate = CountDownLatch(1)
  private val firstMemoriesArrived = CountDownLatch(1)
  private val memoriesArrived = CountDownLatch(2)

  // Goes into the ids, for photos that the server gets later.
  @Volatile private var newest = ""

  @Volatile private var isDown = false

  @Volatile private var now = LocalDateTime.of(2026, 1, 1, 12, 0)

  @Before
  fun setUp() {
    // The ViewModel's work resumes from OkHttp threads, so avoid a looper-bound Main here.
    Dispatchers.setMain(Dispatchers.Default)
    server = MockWebServer()
    server.start()
    settingsStore =
      SettingsStore(
        PreferenceDataStoreFactory.create(
          produceFile = { tempFolder.newFile("settings.preferences_pb") }
        ),
        FakeApiKeyCipher(),
      )
    val clients =
      createImmichClients(
        apiKey = settingsStore.apiKeySupplier,
        serverBaseUrl = settingsStore.serverUrlSupplier,
      )
    repository =
      ImmichRepository(clients.api, settingsStore, FileAssetCache(tempFolder.newFolder()))
  }

  @After
  fun tearDown() {
    memoriesGate.countDown()
    server.shutdown()
    Dispatchers.resetMain()
  }

  private fun heroBody(id: String) =
    """{"assets": {"items": [{"id": "$id", "type": "IMAGE", "originalFileName": "$id.jpg",""" +
      """ "isFavorite": false, "localDateTime": "2026-01-01T00:00:00Z"}], "nextPage": null}}"""

  private fun memoriesBody(id: String) =
    """[{"data": {"year": 2020}, "assets": [{"id": "$id", "type": "IMAGE",""" +
      """ "originalFileName": "$id.jpg", "isFavorite": false,""" +
      """ "localDateTime": "2020-01-01T00:00:00Z"}]}]"""

  // The hero id and memory id are derived from the api key header, so a response can be traced to
  // the settings generation that requested it. Memories block on the gate until the test opens it.
  private fun serve() {
    server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
          val key = request.getHeader("x-api-key").orEmpty()
          return when {
            isDown -> {
              MockResponse().setResponseCode(502)
            }
            request.path == "/api/search/metadata" -> {
              MockResponse().setBody(heroBody("hero-$key$newest"))
            }
            request.path?.startsWith("/api/memories") == true -> {
              firstMemoriesArrived.countDown()
              memoriesArrived.countDown()
              memoriesGate.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)
              MockResponse().setBody(memoriesBody("memory-$key$newest"))
            }
            else -> {
              MockResponse().setResponseCode(404)
            }
          }
        }
      }
  }

  private fun connect(apiKey: String) = runBlocking {
    settingsStore.setServerUrl(server.url("/").toString())
    settingsStore.setApiKey(apiKey)
  }

  @Test
  fun `hero is published while the memories request is still in flight`() = runBlocking {
    serve()
    connect("k1")
    val viewModel = HomeViewModel(settingsStore, repository)

    val state = withTimeout(TIMEOUT_MS) { viewModel.uiState.first { it.hasHero() } }

    assertEquals("hero-k1", (state as HomeUiState.Connected).hero?.id)
    assertNull(state.memories)
    assertEquals(1, memoriesGate.count)

    memoriesGate.countDown()
    val full = withTimeout(TIMEOUT_MS) { viewModel.uiState.first { it.hasMemory() } }
    assertEquals("hero-k1", (full as HomeUiState.Connected).hero?.id)
    assertEquals("memory-k1", full.memories?.assets?.first()?.id)
  }

  @Test
  fun `a settings change cancels in-flight work and drops its late results`() = runBlocking {
    serve()
    connect("k1")
    val viewModel = HomeViewModel(settingsStore, repository)
    withTimeout(TIMEOUT_MS) { viewModel.uiState.first { it.hasHero() } }
    // The hero is published independently, so wait for the first memories request to be in flight.
    assertTrue(firstMemoriesArrived.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))

    settingsStore.setApiKey("k2")
    // Second generation's memories request has arrived too, so the first one is truly in flight.
    assertTrue(memoriesArrived.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))
    withTimeout(TIMEOUT_MS) {
      viewModel.uiState.first { (it as? HomeUiState.Connected)?.hero?.id == "hero-k2" }
    }

    memoriesGate.countDown()
    withTimeout(TIMEOUT_MS) { viewModel.uiState.first { it.hasMemory() } }
    // Give a wrongly surviving k1 fetch time to land; it must not overwrite or appear.
    Thread.sleep(SETTLE_MS)

    val state = viewModel.uiState.value as HomeUiState.Connected
    assertEquals("hero-k2", state.hero?.id)
    assertEquals("memory-k2", state.memories?.assets?.first()?.id)
  }

  @Test
  fun `the next day Home gets a new latest photo and new memories`() = runBlocking {
    serve()
    memoriesGate.countDown()
    connect("k1")
    val viewModel = HomeViewModel(settingsStore, repository, ::now)
    viewModel.await("hero-k1", "memory-k1")

    newest = "-2"
    now = now.plusDays(1)
    viewModel.onShown()

    viewModel.await("hero-k1-2", "memory-k1-2")
  }

  @Test
  fun `cards stay while the server is down and are refreshed once it is back`() = runBlocking {
    serve()
    memoriesGate.countDown()
    connect("k1")
    // What the server had when the list of all photos was opened last.
    newest = "-old"
    repository.timeline()
    newest = ""
    val viewModel = HomeViewModel(settingsStore, repository, ::now)
    viewModel.await("hero-k1", "memory-k1")

    isDown = true
    now = now.plusDays(1)
    viewModel.onShown()
    Thread.sleep(SETTLE_MS)
    viewModel.await("hero-k1", "memory-k1")

    isDown = false
    newest = "-2"
    now = now.plusSeconds(1)
    viewModel.onShown()
    viewModel.await("hero-k1-2", "memory-k1-2")
  }

  private suspend fun HomeViewModel.await(hero: String, memory: String) {
    withTimeout(TIMEOUT_MS) {
      uiState.first {
        it is HomeUiState.Connected &&
          it.hero?.id == hero &&
          it.memories?.assets?.first()?.id == memory
      }
    }
  }

  private fun HomeUiState.hasHero() = (this as? HomeUiState.Connected)?.hero != null

  private fun HomeUiState.hasMemory() = (this as? HomeUiState.Connected)?.memories != null
}
