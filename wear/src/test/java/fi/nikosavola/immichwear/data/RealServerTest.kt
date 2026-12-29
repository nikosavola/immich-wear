package fi.nikosavola.immichwear.data

import fi.nikosavola.immichwear.FakeImmich
import fi.nikosavola.immichwear.data.api.AssetThumbnailSize
import fi.nikosavola.immichwear.data.api.ServerAccess
import fi.nikosavola.immichwear.data.api.createImmichClients
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.data.api.dto.SmartSearchRequest
import fi.nikosavola.immichwear.data.api.thumbnailUrl
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import retrofit2.HttpException

private const val PHOTOS = 35
private const val FIRST_PAGE = 30

/**
 * Everything the watch asks a server for, against a real one that scripts/immich_server.py has
 * filled. Skipped without it. CI runs this against several versions of Immich.
 */
class RealServerTest {
  @get:Rule internal val immich = FakeImmich()

  private val url: String? = System.getenv("IMMICH_TEST_URL")
  private val key: String = System.getenv("IMMICH_TEST_KEY").orEmpty()
  private val repository
    get() = immich.repository

  @Before
  fun signIn() {
    assumeTrue("IMMICH_TEST_URL is not set", url != null)
    assertEquals("test@example.org", ask { connect(url!!, key) }.email)
  }

  private fun <T> ask(request: suspend ImmichRepository.() -> ImmichResult<T>): T {
    val result = runBlocking { repository.request() }
    assertTrue("$result", result is ImmichResult.Success && !result.fromCache)
    return (result as ImmichResult.Success).value
  }

  @Test
  fun `a wrong key is refused`() {
    val result = runBlocking { repository.connect(url!!, "wrong") }

    assertEquals(ImmichResult.Failure(ImmichError.Unauthorized), result)
  }

  @Test
  fun `all photos but the archived one come in pages, newest first`() {
    val first = ask { timeline() }
    val second = ask { timeline(first.nextPage) }

    assertEquals(FIRST_PAGE, first.items.size)
    assertEquals(null, second.nextPage)
    val dates = (first.items + second.items).map { it.localDateTime }
    assertEquals(PHOTOS, dates.distinct().size)
    assertEquals(dates.sortedDescending(), dates)
    assertEquals(first.items.first().id, ask { latestAsset() }?.id)
  }

  @Test
  fun `a list until a day begins with the photos of that day`() {
    val day = LocalDate.now(ZoneOffset.UTC).minusDays(10)

    val photos = ask { timeline(until = day) }.items

    assertEquals("$day", photos.first().localDateTime.take("$day".length))
    assertEquals(PHOTOS - 10, photos.size)
  }

  @Test
  fun `a favorite is set and removed`() {
    val photo = ask { timeline() }.items[1]

    ask { setFavorite(photo.id, isFavorite = true) }
    assertEquals(listOf(photo.id), ask { favorites() }.items.map(AssetDto::id))
    assertTrue(ask { asset(photo.id) }.isFavorite)

    ask { setFavorite(photo.id, isFavorite = false) }
    assertEquals(emptyList<AssetDto>(), ask { favorites() }.items)
    assertFalse(ask { asset(photo.id) }.isFavorite)
  }

  @Test
  fun `an album lists as many photos as it says it has`() {
    val album = ask { albums() }.single { it.albumName == "Trip" }

    // Without the archived one before version 3.
    assertTrue("${album.assetCount}", album.assetCount in 4..5)
    assertEquals(album.assetCount, ask { albumAssets(album.id) }.items.size)
  }

  @Test
  fun `an album of someone else lists their photos`() {
    val album = ask { albums() }.single { it.albumName == "Shared" }

    assertEquals(2, album.assetCount)
    assertEquals(2, ask { albumAssets(album.id) }.items.size)
  }

  @Test
  fun `an album with many photos of one's own also lists those of others`() {
    val album = ask { albums() }.single { it.albumName == "Family" }

    var page = ask { albumAssets(album.id) }
    val photos = page.items.toMutableList()
    while (page.nextPage != null) {
      page = ask { albumAssets(album.id, page.nextPage) }
      photos += page.items
    }

    assertEquals(PHOTOS + 2, album.assetCount)
    assertEquals(PHOTOS + 2, photos.distinctBy { it.id }.size)
  }

  @Test
  fun `the memories of today have their photos and their year`() {
    val memory = ask { memories() }.single()

    assertEquals(LocalDate.now(ZoneOffset.UTC).year - 2, memory.data.year)
    assertEquals(2, memory.assets.size)
  }

  // Its machine learning is turned off, but it checks the request before it says so.
  @Test
  fun `a search is understood and answered with why there is none`() {
    val api = createImmichClients { ServerAccess(url, key) }.api
    val refusal =
      assertThrows(HttpException::class.java) {
        runBlocking { api.searchSmart(SmartSearchRequest("sea", 30, page = 2, language = "en-US")) }
      }
    val reason = refusal.response()?.errorBody()?.string().orEmpty()
    assertTrue(reason, "Smart search is not enabled" in reason)

    val result = runBlocking { repository.photosLike("sea") }

    assertEquals(ImmichResult.Failure(ImmichError.SearchTurnedOff), result)
  }

  @Test
  fun `the statistics count the photos, also the archived one`() {
    assertEquals(PHOTOS + 1, ask { assetStatistics() }.images)
  }

  @Test
  fun `a photo has its picture in each size`() {
    val photo = ask { timeline() }.items.first()
    val client = createImmichClients(immich.settingsStore.accessSupplier).okHttpClient

    for (size in AssetThumbnailSize.entries) {
      val request = Request.Builder().url(thumbnailUrl(photo.id, size)).build()
      client.newCall(request).execute().use { response ->
        assertEquals("$size", 200, response.code)
        assertTrue("$size", response.header("Content-Type").orEmpty().startsWith("image/"))
      }
    }
  }
}
