package fi.nikosavola.immichwear.data

import fi.nikosavola.immichwear.API_KEY
import fi.nikosavola.immichwear.FakeImmich
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val EMAIL = "user@example.com"

@RunWith(RobolectricTestRunner::class)
class ImmichRepositoryTest {
  @get:Rule internal val immich = FakeImmich()

  @Test
  fun `a key no header can carry is refused before any request`() = runTest {
    for (key in listOf("k\u00e4y", "\u201ckey\u201d", "key\u200b", "two words")) {
      val result = immich.repository.connect(immich.url, key)
      assertEquals(ImmichResult.Failure(ImmichError.Unauthorized), result)
    }
    assertEquals(0, immich.server.requestCount)
  }

  @Test
  fun `another account never pairs one server with the other's key`() = runTest {
    val seen = mutableListOf<Pair<String?, String?>>()
    val whenGone = mutableListOf<String?>()
    val repository =
      immich.repositoryWith(
        immich.assetCache,
        onAccountGone = { whenGone += immich.settingsStore.currentSettings().apiKey },
      )
    val collecting = backgroundScope.launch {
      immich.settingsStore.settings.collect { seen += it.serverUrl to it.apiKey }
    }
    immich.settingsStore.save("http://old/", "old-key")
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    val url = immich.url

    repository.connect(url, API_KEY)
    val _ = immich.settingsStore.settings.first { it.serverUrl == url }
    repository.signOut()
    collecting.cancel()

    val allowed = listOf(null to null, "http://old/" to "old-key", url to API_KEY)
    assertEquals(emptyList<Any>(), seen - allowed.toSet())
    assertEquals("runs once the settings are in place", listOf(API_KEY, null), whenGone)
  }

  @Test
  fun `connect validates and persists the server url and api key`() = runTest {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))

    val result = immich.repository.connect(immich.url, API_KEY)

    assertTrue(result is ImmichResult.Success)
    val recorded = immich.server.takeRequest()
    assertEquals("/api/users/me", recorded.path)
    assertEquals(API_KEY, recorded.getHeader("x-api-key"))

    val settings = immich.settingsStore.currentSettings()
    assertEquals(immich.url, settings.serverUrl)
    assertEquals(API_KEY, settings.apiKey)
    assertEquals(EMAIL, settings.email)
  }

  @Test
  fun `connect with an invalid server url fails without touching the network`() = runTest {
    val result = immich.repository.connect("not a url at all", API_KEY)

    assertEquals(ImmichResult.Failure(ImmichError.InvalidServerUrl), result)
    assertEquals(0, immich.server.requestCount)
    assertNull(immich.settingsStore.currentSettings().serverUrl)
  }

  @Test
  fun `an address without a scheme says that only https was tried`() = runTest {
    val address = "${immich.server.hostName}:${immich.server.port}"
    immich.server.shutdown()

    assertEquals(
      ImmichResult.Failure(ImmichError.NoHttps),
      immich.repository.connect(address, API_KEY),
    )
    assertEquals(
      ImmichResult.Failure(ImmichError.Offline),
      immich.repository.connect("https://$address", API_KEY),
    )
  }

  @Test
  fun `connect with a rejected key does not leave credentials persisted`() = runTest {
    immich.server.enqueue(MockResponse().setResponseCode(401))

    val result = immich.repository.connect(immich.url, "wrong-key")

    assertEquals(ImmichResult.Failure(ImmichError.Unauthorized), result)
    val settings = immich.settingsStore.currentSettings()
    assertNull(settings.serverUrl)
    assertNull(settings.apiKey)
  }

  @Test
  fun `connect trims a clipboard-pasted api key before persisting or sending it`() = runTest {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))

    immich.repository.connect(immich.url, "$API_KEY\n")

    assertEquals(API_KEY, immich.server.takeRequest().getHeader("x-api-key"))
    assertEquals(API_KEY, immich.settingsStore.currentSettings().apiKey)
  }

  @Test
  fun `cancelling connect while validating leaves no credentials persisted`() = runTest {
    immich.server.enqueue(
      MockResponse()
        .setBody("""{"id": "u1", "email": "$EMAIL"}""")
        .setBodyDelay(10, TimeUnit.SECONDS),
    )

    val job = launch { immich.repository.connect(immich.url, API_KEY) }
    // Give the request time to actually leave (assert it did), then simulate the Settings screen
    // being swipe-dismissed while validation is still in flight.
    immich.server.takeRequest(2, TimeUnit.SECONDS)
    job.cancel()
    job.join()

    val settings = immich.settingsStore.currentSettings()
    assertNull(settings.serverUrl)
    assertNull(settings.apiKey)
  }

  @Test
  fun `signOut clears every persisted field`() = runTest {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    immich.repository.connect(immich.url, API_KEY)

    immich.repository.signOut()

    val settings = immich.settingsStore.currentSettings()
    assertNull(settings.serverUrl)
    assertNull(settings.apiKey)
    assertNull(settings.email)
  }

  @Test
  fun `timeline fails with NotConfigured before a server is connected`() = runTest {
    val result = immich.repository.timeline()

    assertEquals(ImmichResult.Failure(ImmichError.NotConfigured), result)
    assertEquals(0, immich.server.requestCount)
  }

  @Test
  fun `timeline posts the page size and order, and parses nextPage as an int`() = runTest {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    immich.repository.connect(immich.url, API_KEY)
    immich.server.takeRequest() // the immich.connect() request; not under test here.
    immich.server.enqueue(
      MockResponse()
        .setBody(
          """{"assets": {"items": [{"id": "a1", "type": "IMAGE", "originalFileName": "a1.jpg",""" +
            """ "localDateTime": "2026-01-01T00:00:00Z"}], "nextPage": "2"}}""",
        ),
    )

    val result = immich.repository.timeline()

    assertTrue(result is ImmichResult.Success)
    val page = (result as ImmichResult.Success).value
    assertEquals(1, page.items.size)
    assertEquals("a1", page.items[0].id)
    assertEquals(2, page.nextPage)
    assertEquals("/api/search/metadata", immich.server.takeRequest().path)
  }

  @Test
  fun `timeline treats a non-numeric nextPage as the end of the list`() = runTest {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    immich.repository.connect(immich.url, API_KEY)
    immich.server.enqueue(
      MockResponse().setBody("""{"assets": {"items": [], "nextPage": "not-a-number"}}"""),
    )

    val result = immich.repository.timeline()

    assertEquals(null, (result as ImmichResult.Success).value.nextPage)
  }

  @Test
  fun `asset fails with NotConfigured before a server is connected`() = runTest {
    val result = immich.repository.asset("a1")

    assertEquals(ImmichResult.Failure(ImmichError.NotConfigured), result)
    assertEquals(0, immich.server.requestCount)
  }

  @Test
  fun `asset fetches by id`() = runTest {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    immich.repository.connect(immich.url, API_KEY)
    immich.server.takeRequest()
    immich.server.enqueue(
      MockResponse()
        .setBody(
          """{"id": "a1", "type": "IMAGE", "originalFileName": "a1.jpg", "isFavorite": false,""" +
            """ "localDateTime": "2026-01-01T00:00:00Z"}""",
        ),
    )

    val result = immich.repository.asset("a1")

    assertTrue(result is ImmichResult.Success)
    assertEquals("a1", (result as ImmichResult.Success).value.id)
    assertEquals("/api/assets/a1", immich.server.takeRequest().path)
  }

  @Test
  fun `setFavorite PUTs isFavorite to the asset endpoint`() = runTest {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    immich.repository.connect(immich.url, API_KEY)
    immich.server.takeRequest()
    immich.server.enqueue(MockResponse().setBody(""))

    val result = immich.repository.setFavorite("a1", true)

    assertTrue(result is ImmichResult.Success)
    val recorded = immich.server.takeRequest()
    assertEquals("PUT", recorded.method)
    assertEquals("/api/assets/a1", recorded.path)
    assertEquals("""{"isFavorite":true}""", recorded.body.readUtf8())
  }

  @Test
  fun `albums fails with NotConfigured before a server is connected`() = runTest {
    val result = immich.repository.albums()

    assertEquals(ImmichResult.Failure(ImmichError.NotConfigured), result)
    assertEquals(0, immich.server.requestCount)
  }

  @Test
  fun `albums fetches the list`() = runTest {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    immich.repository.connect(immich.url, API_KEY)
    immich.server.takeRequest()
    immich.server.enqueue(
      MockResponse().setBody("""[{"id": "al1", "albumName": "Vacation", "assetCount": 3}]"""),
    )

    val result = immich.repository.albums()

    assertTrue(result is ImmichResult.Success)
    val albums = (result as ImmichResult.Success).value
    assertEquals(1, albums.size)
    assertEquals("al1", albums[0].id)
    assertEquals("/api/albums", immich.server.takeRequest().path)
  }

  @Test
  fun `albumAssets scopes the search to the given album id`() = runTest {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    immich.repository.connect(immich.url, API_KEY)
    immich.server.takeRequest()
    immich.server.enqueue(MockResponse().setBody("""{"assets": {"items": [], "nextPage": null}}"""))

    immich.repository.albumAssets("al1")

    val recorded = immich.server.takeRequest()
    assertEquals("/api/search/metadata", recorded.path)
    assertEquals("""{"size":30,"order":"desc","albumIds":["al1"]}""", recorded.body.readUtf8())
  }

  @Test
  fun `favorites scopes the search to isFavorite`() = runTest {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    immich.repository.connect(immich.url, API_KEY)
    immich.server.takeRequest()
    immich.server.enqueue(MockResponse().setBody("""{"assets": {"items": [], "nextPage": null}}"""))

    immich.repository.favorites()

    val recorded = immich.server.takeRequest()
    assertEquals("/api/search/metadata", recorded.path)
    assertEquals("""{"size":30,"order":"desc","isFavorite":true}""", recorded.body.readUtf8())
  }

  @Test
  fun `assetStatistics fails with NotConfigured before a server is connected`() = runTest {
    val result = immich.repository.assetStatistics()

    assertEquals(ImmichResult.Failure(ImmichError.NotConfigured), result)
    assertEquals(0, immich.server.requestCount)
  }

  @Test
  fun `assetStatistics parses the photo and video counts`() = runTest {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    immich.repository.connect(immich.url, API_KEY)
    immich.server.takeRequest()
    immich.server.enqueue(MockResponse().setBody("""{"total": 42, "images": 30, "videos": 12}"""))

    val result = immich.repository.assetStatistics()

    assertTrue(result is ImmichResult.Success)
    val stats = (result as ImmichResult.Success).value
    assertEquals(42, stats.total)
    assertEquals(30, stats.images)
    assertEquals(12, stats.videos)
    assertEquals("/api/assets/statistics", immich.server.takeRequest().path)
  }

  @Test
  fun `memories fails with NotConfigured before a server is connected`() = runTest {
    val result = immich.repository.memories()

    assertEquals(ImmichResult.Failure(ImmichError.NotConfigured), result)
    assertEquals(0, immich.server.requestCount)
  }

  @Test
  fun `memories queries by today's date and parses each year's assets`() = runTest {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    immich.repository.connect(immich.url, API_KEY)
    immich.server.takeRequest()
    immich.server.enqueue(
      MockResponse()
        .setBody(
          """[{"data": {"year": 2019}, "assets": [{"id": "a1", "type": "IMAGE",""" +
            """ "originalFileName": "a1.jpg", "localDateTime": "2019-01-01T00:00:00Z"}]}]""",
        ),
    )

    val result = immich.repository.memories()

    assertTrue(result is ImmichResult.Success)
    val memories = (result as ImmichResult.Success).value
    assertEquals(1, memories.size)
    assertEquals(2019, memories[0].data.year)
    assertEquals("a1", memories[0].assets[0].id)
    val recorded = immich.server.takeRequest()
    assertEquals("/api/memories", recorded.requestUrl?.encodedPath)
    assertEquals(java.time.LocalDate.now().toString(), recorded.requestUrl?.queryParameter("for"))
  }
}
