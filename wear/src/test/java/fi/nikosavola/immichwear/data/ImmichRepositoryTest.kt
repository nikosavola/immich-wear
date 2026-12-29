package fi.nikosavola.immichwear.data

import fi.nikosavola.immichwear.API_KEY
import fi.nikosavola.immichwear.FakeImmich
import java.time.LocalDate
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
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
    val recorded = immich.takeRequest()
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

    assertEquals(API_KEY, immich.takeRequest().getHeader("x-api-key"))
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
    immich.takeRequest() // the immich.connect() request; not under test here.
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
    assertEquals("/api/search/metadata", immich.takeRequest().path)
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
  fun `asset fetches by id`() = runTest {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    immich.repository.connect(immich.url, API_KEY)
    immich.takeRequest()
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
    assertEquals("/api/assets/a1", immich.takeRequest().path)
  }

  @Test
  fun `setFavorite PUTs isFavorite to the asset endpoint`() = runTest {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    immich.repository.connect(immich.url, API_KEY)
    immich.takeRequest()
    immich.server.enqueue(MockResponse().setBody(""))

    val result = immich.repository.setFavorite("a1", true)

    assertTrue(result is ImmichResult.Success)
    val recorded = immich.takeRequest()
    assertEquals("PUT", recorded.method)
    assertEquals("/api/assets/a1", recorded.path)
    assertEquals("""{"isFavorite":true}""", recorded.body.readUtf8())
  }

  private fun album(id: String, assets: String = "", isShared: Boolean = false) =
    """{"id": "$id", "albumName": "Name", "assetCount": 2, "shared": $isShared,""" +
      """ "assets": [$assets]}"""

  private fun photo(id: String, day: Int) =
    """{"id": "$id", "type": "IMAGE", "originalFileName": "$id.jpg", "isFavorite": false,""" +
      """ "localDateTime": "2026-01-0${day}T00:00:00Z"}"""

  // Somebody else shared "al2", and "al1" is only the user's own. Old servers don't find "a2".
  private fun serveAlbums(version: Int, nextPage: Int? = null): List<RecordedRequest> {
    val requests = CopyOnWriteArrayList<RecordedRequest>()
    val isOld = version < 3
    immich.server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
          requests += request
          val found = if (isOld) photo("a1", day = 1) else photo("a1", 1) + "," + photo("a2", 2)
          val body =
            when (request.path) {
              "/api/server/version" -> """{"major": $version, "minor": 7, "patch": 5}"""
              "/api/albums" ->
                if (isOld) "[${album("al1")}]" else "[${album("al1")},${album("al2")}]"
              "/api/albums?shared=true" -> "[${album("al1")},${album("al2")}]"
              "/api/search/metadata" ->
                """{"assets": {"items": [$found], "nextPage": ${nextPage?.let { "\"$it\"" }}}}"""
              "/api/albums/al1?withoutAssets=true" -> album("al1")
              "/api/albums/al2?withoutAssets=true" -> album("al2", isShared = true)
              "/api/albums/al1",
              "/api/albums/al2" -> album("al", photo("a1", day = 1) + "," + photo("a2", day = 2))
              else -> error("${request.path}")
            }
          return MockResponse().setBody(body)
        }
      }
    immich.connect()
    return requests
  }

  private fun <T> ImmichResult<T>.value(): T = (this as ImmichResult.Success).value

  @Test
  fun `albums that others shared are listed on every server version`() = runTest {
    for (version in 2..3) {
      val requests = serveAlbums(version)

      assertEquals(listOf("al1", "al2"), immich.repository.albums().value().map { it.id })
      assertEquals(version == 2, requests.any { it.path == "/api/albums?shared=true" })
    }
  }

  @Test
  fun `the photos of others in an album are shown on every server version`() = runTest {
    for (version in 2..3) {
      val requests = serveAlbums(version)

      val page = immich.repository.albumAssets("al2").value()

      assertEquals(
        if (version == 2) listOf("a2", "a1") else listOf("a1", "a2"),
        page.items.map { it.id },
      )
      assertEquals(null, page.nextPage)
      assertEquals(version == 2, requests.any { it.path == "/api/albums/al2" })
      val search = requests.single { it.path == "/api/search/metadata" }
      assertEquals("""{"size":30,"order":"desc","albumIds":["al2"]}""", search.body.readUtf8())
    }
  }

  @Test
  fun `the photos of others are also shown next to many of one's own`() = runTest {
    serveAlbums(version = 2, nextPage = 2)

    val page = immich.repository.albumAssets("al2").value()

    assertEquals(listOf("a2", "a1"), page.items.map { it.id })
    assertEquals(null, page.nextPage)
  }

  @Test
  fun `an archived photo in an album of one's own is shown on every server version`() = runTest {
    for (version in 2..3) {
      serveAlbums(version)

      val photos = immich.repository.albumAssets("al1").value().items.map { it.id }
      assertEquals(setOf("a1", "a2"), photos.toSet())
    }
  }

  @Test
  fun `an album of one's own comes in pages on every server version`() = runTest {
    for (version in 2..3) {
      serveAlbums(version, nextPage = 2)

      assertEquals(2, immich.repository.albumAssets("al1").value().nextPage)
    }
  }

  @Test
  fun `albums are still listed when the server doesn't tell its version`() = runTest {
    immich.serve("/api/albums" to "[${album("al1")}]")
    immich.connect()

    assertEquals(listOf("al1"), immich.repository.albums().value().map { it.id })
  }

  @Test
  fun `a list until a day includes that whole day where the watch is`() = runTest {
    val home = TimeZone.getDefault()
    TimeZone.setDefault(TimeZone.getTimeZone("Europe/Helsinki"))
    try {
      immich.connect()
      immich.server.enqueue(
        MockResponse().setBody("""{"assets": {"items": [], "nextPage": null}}"""),
      )

      immich.repository.timeline(page = 2, until = LocalDate.of(2024, 6, 3))
    } finally {
      TimeZone.setDefault(home)
    }

    assertEquals(
      """{"size":30,"order":"desc","page":2,"takenBefore":"2024-06-03T21:00:00Z",""" +
        """"visibility":"timeline"}""",
      immich.takeRequest().body.readUtf8(),
    )
  }

  @Test
  fun `favorites scopes the search to isFavorite`() = runTest {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    immich.repository.connect(immich.url, API_KEY)
    immich.takeRequest()
    immich.server.enqueue(MockResponse().setBody("""{"assets": {"items": [], "nextPage": null}}"""))

    immich.repository.favorites()

    val recorded = immich.takeRequest()
    assertEquals("/api/search/metadata", recorded.path)
    assertEquals("""{"size":30,"order":"desc","isFavorite":true}""", recorded.body.readUtf8())
  }

  private fun answerSearch(nextPage: Int?) =
    immich.server.enqueue(
      MockResponse()
        .setBody("""{"assets": {"items": [], "nextPage": ${nextPage?.let { "\"$it\"" }}}}"""),
    )

  @Test
  fun `a description is searched for in the language of the watch`() = runTest {
    immich.connect()
    answerSearch(nextPage = 3)

    val result = immich.repository.photosLike("sunset / 50% \"sea\"", page = 2)

    assertEquals(ImmichResult.Success(TimelinePage(emptyList(), nextPage = 3)), result)
    val recorded = immich.takeRequest()
    assertEquals("/api/search/smart", recorded.path)
    assertEquals(
      """{"query":"sunset / 50% \"sea\"","size":30,"page":2,"language":"en-US"}""",
      recorded.body.readUtf8(),
    )
  }

  @Test
  fun `a search ends before the photos that have nothing to do with it`() = runTest {
    immich.connect()
    answerSearch(nextPage = LAST_SEARCH_PAGE + 1)

    val result = immich.repository.photosLike("sunset", LAST_SEARCH_PAGE)

    assertEquals(ImmichResult.Success(TimelinePage(emptyList(), nextPage = null)), result)
  }

  @Test
  fun `a server without machine learning is told apart from other failures`() = runTest {
    immich.connect()
    for ((code, error) in
      listOf(400 to ImmichError.SearchTurnedOff, 500 to ImmichError.Http(500))) {
      immich.server.enqueue(MockResponse().setResponseCode(code))
      assertEquals(ImmichResult.Failure(error), immich.repository.photosLike("sunset"))
    }
  }

  @Test
  fun `assetStatistics parses the photo and video counts`() = runTest {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    immich.repository.connect(immich.url, API_KEY)
    immich.takeRequest()
    immich.server.enqueue(MockResponse().setBody("""{"total": 42, "images": 30, "videos": 12}"""))

    val result = immich.repository.assetStatistics()

    assertTrue(result is ImmichResult.Success)
    val stats = (result as ImmichResult.Success).value
    assertEquals(42, stats.total)
    assertEquals(30, stats.images)
    assertEquals(12, stats.videos)
    assertEquals("/api/assets/statistics", immich.takeRequest().path)
  }

  @Test
  fun `memories queries by today's date and parses each year's assets`() = runTest {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    immich.repository.connect(immich.url, API_KEY)
    immich.takeRequest()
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
    val recorded = immich.takeRequest()
    assertEquals("/api/memories", recorded.requestUrl?.encodedPath)
    assertEquals(java.time.LocalDate.now().toString(), recorded.requestUrl?.queryParameter("for"))
  }
}
