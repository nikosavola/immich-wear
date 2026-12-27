package fi.nikosavola.immichwear.tile

import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import coil3.asImage
import coil3.memory.MemoryCache
import com.google.common.util.concurrent.ListenableFuture
import fi.nikosavola.immichwear.API_KEY
import fi.nikosavola.immichwear.FakeImmich
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.TestImmichApp
import fi.nikosavola.immichwear.string
import fi.nikosavola.immichwear.ui.detail.formatTakenAt
import fi.nikosavola.immichwear.ui.detail.thumbnailMemoryCacheKey
import fi.nikosavola.immichwear.ui.navigation.ImmichRoutes
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val TIMEOUT_SECONDS = 5L
private const val TAKEN = "2026-01-01T00:00:00Z"

@RunWith(RobolectricTestRunner::class)
@Config(application = TestImmichApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TileContentTest {
  private val app = ApplicationProvider.getApplicationContext<TestImmichApp>()

  @get:Rule internal val immich = FakeImmich()

  private fun connect(search: (isFavorites: Boolean) -> MockResponse) {
    immich.server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse =
          search("\"isFavorite\":true" in request.body.readUtf8())
      }
    runBlocking { app.appContainer.settingsStore.save(immich.url, API_KEY) }
  }

  private fun photos(vararg ids: String): MockResponse {
    val items = ids.joinToString {
      """{"id": "$it", "type": "IMAGE", "originalFileName": "$it.jpg",""" +
        """ "localDateTime": "$TAKEN"}"""
    }
    return MockResponse().setBody("""{"assets": {"items": [$items], "nextPage": null}}""")
  }

  private fun service() = Robolectric.buildService(ImmichTileService::class.java).get()

  private fun tile(): TileBuilders.Tile = runBlocking { service().buildTile(app.appContainer) }

  private fun box(tile: TileBuilders.Tile): LayoutElementBuilders.Box =
    tile.tileTimeline!!.timelineEntries.single().layout!!.root as LayoutElementBuilders.Box

  private fun message(tile: TileBuilders.Tile): String? =
    (box(tile).contents.single() as LayoutElementBuilders.Text).text?.value

  private fun opens(tile: TileBuilders.Tile): String? {
    val launch = box(tile).modifiers?.clickable?.onClick as ActionBuilders.LaunchAction
    val extras = launch.androidActivity!!.keyToExtraMapping
    return (extras[ImmichRoutes.EXTRA_START_DESTINATION] as? ActionBuilders.AndroidStringExtra)
      ?.value
  }

  @Test
  fun `signed out it asks to connect and opens the settings`() {
    val tile = tile()

    assertEquals(string(R.string.home_not_connected), message(tile))
    assertEquals(ImmichRoutes.SETTINGS, opens(tile))
  }

  @Test
  fun `an empty library says that there are no photos`() {
    connect { photos() }

    val tile = tile()

    assertEquals(string(R.string.timeline_empty), message(tile))
    assertNull(opens(tile))
  }

  @Test
  fun `a revoked key says so and opens the settings`() {
    connect { MockResponse().setResponseCode(401) }

    val tile = tile()

    assertEquals(string(R.string.error_unauthorized), message(tile))
    assertEquals(ImmichRoutes.SETTINGS, opens(tile))
  }

  @Test
  fun `a server that can't be reached with nothing saved says so`() {
    connect { photos() }
    immich.server.shutdown()

    val tile = tile()

    assertEquals(string(R.string.error_offline), message(tile))
    assertNull(opens(tile))
  }

  @Test
  fun `a favorite is shown before other photos`() {
    connect { isFavorites -> if (isFavorites) photos("favorite") else photos("recent") }
    putInImageCache("favorite", "recent")

    assertEquals("photo:favorite", tile().resourcesVersion)
  }

  @Test
  fun `a tap on the photo opens it in the list it is from`() {
    connect { isFavorites -> if (isFavorites) photos() else photos("recent") }
    putInImageCache("recent")

    assertEquals(ImmichRoutes.assetDetailFromTimeline("recent"), opens(tile()))
  }

  @Test
  fun `a screen reader hears when the photo was taken`() {
    connect { photos("a1") }
    putInImageCache("a1")

    val name = box(tile()).modifiers?.semantics?.contentDescription?.value

    assertEquals(app.getString(R.string.photo_name, formatTakenAt(app, TAKEN)), name)
  }

  @Test
  fun `without favorites a recent photo is shown`() {
    connect { isFavorites -> if (isFavorites) photos() else photos("recent") }
    putInImageCache("recent")

    assertEquals("photo:recent", tile().resourcesVersion)
  }

  @Test
  fun `the photo is still there when the system asks a new service for it`() {
    connect { photos("a1") }
    putInImageCache("a1")
    val version = tile().resourcesVersion

    val resources = runBlocking { service().buildResources(app.appContainer, version) }

    assertEquals("photo:a1", resources.version)
    assertNotNull(resources.idToImageMapping["photo:a1"]?.inlineResource)
  }

  @Test
  fun `the system gets the tile from a request, and nothing once the service is gone`() {
    val controller = Robolectric.buildService(ImmichTileService::class.java)
    val hold = CountDownLatch(1)
    connect {
      hold.await()
      photos()
    }

    val request = controller.get().requestTile()
    val unanswered = controller.get().requestTile()
    controller.destroy()
    hold.countDown()

    assertThrows(CancellationException::class.java) { unanswered.get(1, TimeUnit.SECONDS) }
    assertTrue(request.isCancelled)
    val tile = service().requestTile().get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
    assertEquals(string(R.string.timeline_empty), message(tile))
  }

  // What the system calls, which the service doesn't make public.
  @Suppress("UNCHECKED_CAST")
  private fun ImmichTileService.requestTile() =
    javaClass
      .getDeclaredMethod("onTileRequest", RequestBuilders.TileRequest::class.java)
      .apply { isAccessible = true }
      .invoke(this, RequestBuilders.TileRequest.Builder().build())
      as ListenableFuture<TileBuilders.Tile>

  // Robolectric crashes when it decodes a downloaded picture.
  private fun putInImageCache(vararg ids: String) {
    val picture = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888).asImage()
    for (id in ids) {
      app.appContainer.imageLoader.memoryCache!![thumbnailMemoryCacheKey(id)] =
        MemoryCache.Value(picture)
    }
  }
}
