package fi.nikosavola.immichwear.tile

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import androidx.test.core.app.ApplicationProvider
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.PhotoImageComplicationData
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import fi.nikosavola.immichwear.API_KEY
import fi.nikosavola.immichwear.FakeImmich
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.TestImmichApp
import fi.nikosavola.immichwear.string
import fi.nikosavola.immichwear.ui.detail.formatTakenAt
import fi.nikosavola.immichwear.ui.navigation.ImmichRoutes
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val TAKEN = "2026-01-01T00:00:00Z"
private const val INSTANCE = 7

@RunWith(RobolectricTestRunner::class)
@Config(application = TestImmichApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoComplicationTest {
  private val app = ApplicationProvider.getApplicationContext<TestImmichApp>()
  private val pictureRequests = CopyOnWriteArrayList<String>()

  @get:Rule internal val immich = FakeImmich()

  // On a computer Coil keeps them in a folder that all tests share.
  @Before fun forgetPictures() = app.appContainer.imageLoader.diskCache!!.clear()

  private fun connect(search: (isFavorites: Boolean) -> MockResponse) {
    immich.server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
          val path = request.path.orEmpty()
          if ("/thumbnail" !in path) {
            return search("\"isFavorite\":true" in request.body.readUtf8())
          }
          pictureRequests += path
          return MockResponse().setHeader("Content-Type", "image/png").setBody(widePhoto())
        }
      }
    runBlocking { app.appContainer.settingsStore.save(immich.url, API_KEY) }
  }

  // Red at the sides that a square leaves out, blue in the middle.
  private fun widePhoto(): Buffer {
    val photo = Bitmap.createBitmap(800, 500, Bitmap.Config.ARGB_8888)
    photo.eraseColor(Color.RED)
    for (x in 150 until 650) for (y in 0 until 500) photo.setPixel(x, y, Color.BLUE)
    val png = ByteArrayOutputStream()
    photo.compress(Bitmap.CompressFormat.PNG, 100, png)
    return Buffer().write(png.toByteArray())
  }

  private fun photos(
    vararg ids: String,
    isFavorite: Boolean = false,
    visibility: String = "timeline",
  ): MockResponse {
    val items = ids.joinToString {
      """{"id": "$it", "type": "IMAGE", "originalFileName": "$it.jpg",""" +
        """ "visibility": "$visibility",""" +
        """ "isFavorite": $isFavorite, "localDateTime": "$TAKEN"}"""
    }
    return MockResponse().setBody("""{"assets": {"items": [$items], "nextPage": null}}""")
  }

  private fun service() = Robolectric.buildService(PhotoComplicationService::class.java).get()

  private fun shown(type: ComplicationType): ComplicationData? = runBlocking {
    service().photoData(app.appContainer, type, INSTANCE)
  }

  private fun picture(icon: Icon): Bitmap = (icon.loadDrawable(app) as BitmapDrawable).bitmap

  private fun spoken(text: ComplicationText?): String =
    text!!.getTextAt(app.resources, Instant.EPOCH).toString()

  private fun opens(data: ComplicationData?): String? =
    shadowOf(data!!.tapAction).savedIntent.getStringExtra(ImmichRoutes.EXTRA_START_DESTINATION)

  @Test
  fun `a face-filling photo is a sharp square from the middle of a favorite`() {
    connect { isFavorites -> if (isFavorites) photos("best", isFavorite = true) else photos("new") }

    val data = shown(ComplicationType.PHOTO_IMAGE) as PhotoImageComplicationData

    val picture = picture(data.photoImage)
    assertEquals(picture.width, picture.height)
    assertTrue("${picture.width} px", picture.width >= 450)
    assertEquals(Color.BLUE, picture.getPixel(2, 2))
    assertTrue(pictureRequests.single(), "best" in pictureRequests.single())
    assertTrue(pictureRequests.single(), "size=preview" in pictureRequests.single())
    assertEquals(ImmichRoutes.assetDetailFromFavorites("best"), opens(data))
    val name = string(R.string.photo_name, formatTakenAt(app, TAKEN))
    assertEquals(name, spoken(data.contentDescription))
  }

  @Test
  fun `a small photo needs only the small picture`() {
    connect { isFavorites -> if (isFavorites) photos() else photos("new") }

    val data = shown(ComplicationType.SMALL_IMAGE) as SmallImageComplicationData

    assertEquals(Color.BLUE, picture(data.smallImage.image).getPixel(2, 2))
    assertTrue(pictureRequests.single(), "size=thumbnail" in pictureRequests.single())
    assertEquals(ImmichRoutes.assetDetailFromTimeline("new"), opens(data))
  }

  @Test
  fun `signed out the last account's photo makes way for the way to sign in`() {
    val data = shown(ComplicationType.PHOTO_IMAGE) as PhotoImageComplicationData

    assertEquals(string(R.string.home_not_connected), spoken(data.contentDescription))
    assertEquals(ImmichRoutes.SETTINGS, opens(data))
  }

  @Test
  fun `a refused key opens the settings`() {
    connect { MockResponse().setResponseCode(401) }

    assertEquals(ImmichRoutes.SETTINGS, opens(shown(ComplicationType.SMALL_IMAGE)))
  }

  @Test
  fun `after a failure the face keeps the photo it has`() {
    connect { photos("a") }
    assertNotNull(shown(ComplicationType.PHOTO_IMAGE))
    connect { MockResponse().setResponseCode(403) }

    assertNull(shown(ComplicationType.PHOTO_IMAGE))
  }

  @Test
  fun `the last account's photo goes when the next one may not see photos`() {
    connect { photos("a") }
    assertNotNull(shown(ComplicationType.PHOTO_IMAGE))
    connect { MockResponse().setResponseCode(403) }
    runBlocking { app.appContainer.settingsStore.save(immich.url, "b", "b@example.org") }

    val data = shown(ComplicationType.PHOTO_IMAGE) as PhotoImageComplicationData

    assertEquals(string(R.string.error_forbidden), spoken(data.contentDescription))
  }

  @Test
  fun `a photo that arrives after signing out isn't shown`() {
    connect { photos("late") }
    val pictures = immich.server.dispatcher
    immich.server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
          if ("/thumbnail" in request.path.orEmpty()) {
            runBlocking { app.appContainer.settingsStore.clear() }
          }
          return pictures.dispatch(request)
        }
      }

    assertNull(shown(ComplicationType.PHOTO_IMAGE))
  }

  @Test
  fun `an archived favorite stays off the face`() {
    connect { isFavorites ->
      val hidden = photos("hidden", isFavorite = true, visibility = "archive")
      if (isFavorites) hidden else photos("recent")
    }

    assertEquals(
      ImmichRoutes.assetDetailFromTimeline("recent"),
      opens(shown(ComplicationType.SMALL_IMAGE)),
    )
  }

  @Test
  fun `favorites that can't be loaded aren't replaced by a recent photo`() {
    connect { isFavorites ->
      MockResponse().setResponseCode(500).takeIf { isFavorites } ?: photos("new")
    }

    val data = shown(ComplicationType.SMALL_IMAGE) as SmallImageComplicationData

    assertEquals(app.getString(R.string.error_http, 500), spoken(data.contentDescription))
  }

  @Test
  fun `a library without photos opens the app`() {
    connect { photos() }

    val data = shown(ComplicationType.SMALL_IMAGE) as SmallImageComplicationData

    assertEquals(string(R.string.timeline_empty), spoken(data.contentDescription))
    assertNull(opens(data))
  }

  @Test
  fun `the picker shows an example of every type the app offers`() {
    val service =
      app.packageManager.getServiceInfo(
        ComponentName(app, PhotoComplicationService::class.java),
        PackageManager.GET_META_DATA,
      )
    val offered =
      service.metaData.getString("android.support.wearable.complications.SUPPORTED_TYPES")!!

    offered.split(",").forEach {
      assertNotNull(it, service().getPreviewData(ComplicationType.valueOf(it)))
    }
    assertEquals(
      ComponentName(app, PhotoComplicationService::class.java),
      app.packageManager
        .queryIntentServices(
          Intent("android.support.wearable.complications.ACTION_COMPLICATION_UPDATE_REQUEST"),
          0,
        )
        .single()
        .serviceInfo
        .let { ComponentName(it.packageName, it.name) },
    )
  }
}
