package fi.nikosavola.immichwear.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import fi.nikosavola.immichwear.data.api.createImmichClients
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val API_KEY = "test-api-key"
private const val EMAIL = "user@example.com"

// Long enough for a request to the local server.
private const val FETCH_MS = 300L

/**
 * [ImmichRepository]'s offline-cache behavior specifically - see [ImmichRepositoryTest] for
 * everything else, which uses the default [NoOpAssetCache] and is unaffected by this.
 */
@RunWith(RobolectricTestRunner::class)
class ImmichRepositoryAssetCacheTest {
  @get:Rule val tempFolder = TemporaryFolder()

  private lateinit var server: MockWebServer
  private lateinit var settingsStore: SettingsStore
  private lateinit var assetCache: AssetCache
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
    assetCache = FileAssetCache(tempFolder.newFolder())
    val clients =
      createImmichClients(
        apiKey = settingsStore.apiKeySupplier,
        serverBaseUrl = settingsStore.serverUrlSupplier,
      )
    repository = ImmichRepository(clients.api, settingsStore, assetCache)
  }

  @After
  fun tearDown() {
    server.shutdown()
  }

  private suspend fun connect() {
    server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    repository.connect(server.url("/").toString(), API_KEY)
    server.takeRequest()
  }

  private fun assetsPage(vararg ids: String): MockResponse {
    val items =
      ids.joinToString(",") {
        """{"id": "$it", "type": "IMAGE", "originalFileName": "$it.jpg",""" +
          """ "localDateTime": "2026-01-01T00:00:00Z"}"""
      }
    return MockResponse().setBody("""{"assets": {"items": [$items], "nextPage": null}}""")
  }

  @Test
  fun `a successful timeline fetch is not marked as from cache`() = runTest {
    connect()
    server.enqueue(assetsPage("a1"))

    val result = repository.timeline() as ImmichResult.Success

    assertFalse(result.fromCache)
  }

  @Test
  fun `timeline falls back to the cache when offline`() = runTest {
    connect()
    server.enqueue(assetsPage("a1", "a2"))
    repository.timeline() // populates the cache
    server.shutdown() // every further request now fails at the transport layer, like being offline

    val result = repository.timeline()

    assertTrue(result is ImmichResult.Success)
    val page = (result as ImmichResult.Success).value
    assertEquals(listOf("a1", "a2"), page.items.map { it.id })
    assertNull(page.nextPage)
    assertTrue(result.fromCache)
  }

  @Test
  fun `favorites falls back to its own cache, not timeline's`() = runTest {
    connect()
    server.enqueue(assetsPage("timeline-1"))
    repository.timeline()
    server.enqueue(assetsPage("fav-1"))
    repository.favorites()
    server.shutdown()

    val result = repository.favorites()

    val page = (result as ImmichResult.Success).value
    assertEquals(listOf("fav-1"), page.items.map { it.id })
  }

  @Test
  fun `timeline without a prior successful fetch has nothing to fall back to`() = runTest {
    connect()
    server.shutdown()

    val result = repository.timeline()

    assertEquals(ImmichResult.Failure(ImmichError.Offline), result)
  }

  @Test
  fun `a load-more page failure does not fall back to the cached first page`() = runTest {
    connect()
    server.enqueue(MockResponse().setBody("""{"assets": {"items": [], "nextPage": "2"}}"""))
    repository.timeline() // page 1
    server.shutdown()

    val result = repository.timeline(page = 2)

    assertEquals(ImmichResult.Failure(ImmichError.Offline), result)
  }

  @Test
  fun `an empty first page is not cached, so an account with nothing to show still reports offline`() =
    runTest {
      connect()
      server.enqueue(MockResponse().setBody("""{"assets": {"items": [], "nextPage": null}}"""))
      repository.favorites() // e.g. an account with zero favorites
      server.shutdown()

      val result = repository.favorites()

      // Not a "successful" empty list: that would hide both the offline indicator and the retry
      // button a real failure gets, behind what looks like a normal empty state.
      assertEquals(ImmichResult.Failure(ImmichError.Offline), result)
    }

  @Test
  fun `a live empty fetch invalidates a previously cached non-empty page`() = runTest {
    connect()
    server.enqueue(assetsPage("fav-1")) // e.g. one favorite, cached
    repository.favorites()
    // The user then un-favorites it - the server now authoritatively reports zero favorites.
    server.enqueue(MockResponse().setBody("""{"assets": {"items": [], "nextPage": null}}"""))
    repository.favorites()
    server.shutdown()

    val result = repository.favorites()

    // Must not resurrect "fav-1" from the stale cache: the live empty answer already invalidated
    // it, so this is a real (if unlikely, immediately-offline) failure, not a fallback.
    assertEquals(ImmichResult.Failure(ImmichError.Offline), result)
  }

  @Test
  fun `a 5xx response also falls back to the cache, like being offline`() = runTest {
    connect()
    server.enqueue(assetsPage("a1"))
    repository.timeline()
    server.enqueue(MockResponse().setResponseCode(503))

    val result = repository.timeline()

    assertTrue(result is ImmichResult.Success)
    assertTrue((result as ImmichResult.Success).fromCache)
  }

  @Test
  fun `a 4xx response does not fall back to the cache`() = runTest {
    connect()
    server.enqueue(assetsPage("a1"))
    repository.timeline()
    server.enqueue(MockResponse().setResponseCode(404))

    val result = repository.timeline()

    assertEquals(ImmichResult.Failure(ImmichError.Http(404)), result)
  }

  @Test
  fun `photos of the last account can't be saved while another one signs in`() = runBlocking {
    server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse =
          if (request.path == "/api/users/me") {
            MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}""")
          } else {
            assetsPage("of-${request.getHeader("x-api-key")}")
          }
      }
    val url = server.url("/").toString()
    var fetchWhileClearing: Job? = null
    val cacheWithAScreenOpen =
      object : AssetCache by assetCache {
        override suspend fun clear() {
          assetCache.clear()
          fetchWhileClearing = launch(Dispatchers.IO) { repository.timeline() }
          delay(FETCH_MS)
        }
      }
    val clients = createImmichClients(settingsStore.apiKeySupplier, settingsStore.serverUrlSupplier)
    repository = ImmichRepository(clients.api, settingsStore, cacheWithAScreenOpen)
    settingsStore.save(url, "old")

    repository.connect(url, "new")
    fetchWhileClearing?.join()

    assertEquals(listOf("of-new"), assetCache.load("timeline")?.map { it.id })
  }

  @Test
  fun `a screen that is open during the sign-in doesn't see the last account's photos`() =
    runBlocking {
      val slowToClear =
        object : AssetCache by assetCache {
          override suspend fun clear() {
            delay(FETCH_MS)
            assetCache.clear()
          }
        }
      val clients =
        createImmichClients(settingsStore.apiKeySupplier, settingsStore.serverUrlSupplier)
      repository = ImmichRepository(clients.api, settingsStore, slowToClear)
      val url = server.url("/").toString()
      settingsStore.save(url, "old")
      server.enqueue(
        MockResponse()
          .setBody(
            """[{"data": {"year": 2020}, "assets": [{"id": "a1", "type": "IMAGE",""" +
              """ "originalFileName": "a1.jpg", "localDateTime": "2020-01-01T00:00:00Z"}]}]""",
          ),
      )
      repository.memories()
      assertTrue(repository.expectsMemories())
      server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))

      // Home asks as soon as the settings change.
      val expectsMemories = async {
        val _ = settingsStore.settings.first { it.apiKey == "new" }
        repository.expectsMemories()
      }
      repository.connect(url, "new")

      assertFalse(expectsMemories.await())
    }

  @Test
  fun `an answer from before the sign-out isn't saved after it`() = runBlocking {
    connect()
    val hold = CountDownLatch(1)
    val arrived = CountDownLatch(1)
    server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
          arrived.countDown()
          hold.await()
          return assetsPage("a1")
        }
      }
    val fetch = launch(Dispatchers.IO) { repository.timeline() }
    withContext(Dispatchers.IO) { arrived.await() }

    repository.signOut()
    hold.countDown()
    fetch.join()

    assertNull(assetCache.load("timeline"))
  }

  @Test
  fun `signing out finishes when the screen is left halfway`() = runBlocking {
    connect()
    server.enqueue(assetsPage("a1"))
    repository.timeline()
    val isClearing = CompletableDeferred<Unit>()
    val slowToClear =
      object : AssetCache by assetCache {
        override suspend fun clear() {
          isClearing.complete(Unit)
          delay(FETCH_MS)
          assetCache.clear()
        }
      }
    var isAccountGone = false
    val clients = createImmichClients(settingsStore.apiKeySupplier, settingsStore.serverUrlSupplier)
    repository =
      ImmichRepository(
        clients.api,
        settingsStore,
        slowToClear,
        onAccountGone = { isAccountGone = true },
      )

    val signOut = launch { repository.signOut() }
    isClearing.await()
    signOut.cancelAndJoin()

    assertNull(assetCache.load("timeline"))
    assertTrue(isAccountGone)
  }

  @Test
  fun `signOut clears the cache`() = runTest {
    connect()
    server.enqueue(assetsPage("a1"))
    repository.timeline()

    repository.signOut()

    assertNull(assetCache.load("timeline"))
  }

  @Test
  fun `connecting to a server clears any cache left over from a previous account`() = runTest {
    connect()
    server.enqueue(assetsPage("a1"))
    repository.timeline()
    assertEquals(listOf("a1"), assetCache.load("timeline")?.map { it.id })

    connect() // simulates signing into a different (or the same) server again

    assertNull(assetCache.load("timeline"))
  }

  @Test
  fun `latestAsset requests a single item and leaves the cached first page alone`() = runTest {
    connect()
    server.enqueue(assetsPage("a1", "a2", "a3"))
    repository.timeline() // populates the cache with a full page
    server.takeRequest()
    server.enqueue(assetsPage("n1"))

    val result = repository.latestAsset()

    assertEquals("n1", (result as ImmichResult.Success).value?.id)
    assertTrue(server.takeRequest().body.readUtf8().contains(""""size":1"""))
    assertEquals(listOf("a1", "a2", "a3"), assetCache.load("timeline")?.map { it.id })
  }

  @Test
  fun `latestAsset on an empty library is null and does not invalidate the cache`() = runTest {
    connect()
    server.enqueue(assetsPage("a1", "a2"))
    repository.timeline()
    server.enqueue(assetsPage())

    val result = repository.latestAsset()

    assertNull((result as ImmichResult.Success).value)
    assertEquals(listOf("a1", "a2"), assetCache.load("timeline")?.map { it.id })
  }

  @Test
  fun `latestAsset falls back to the head of the cached first page when offline`() = runTest {
    connect()
    server.enqueue(assetsPage("a1", "a2"))
    repository.timeline()
    server.shutdown()

    val result = repository.latestAsset()

    assertEquals("a1", (result as ImmichResult.Success).value?.id)
    assertTrue(result.fromCache)
  }

  @Test
  fun `latestAsset with nothing cached reports offline`() = runTest {
    connect()
    server.shutdown()

    assertEquals(ImmichResult.Failure(ImmichError.Offline), repository.latestAsset())
  }
}
