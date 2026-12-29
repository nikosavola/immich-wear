package fi.nikosavola.immichwear.ux

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.SuccessResult
import fi.nikosavola.immichwear.data.api.dto.AlbumDto
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.data.api.dto.AssetTypeEnum
import fi.nikosavola.immichwear.data.api.dto.ExifInfoDto
import fi.nikosavola.immichwear.data.api.dto.MemoryDataDto
import fi.nikosavola.immichwear.data.api.dto.MemoryDto
import fi.nikosavola.immichwear.data.api.dto.MetadataSearchRequest
import fi.nikosavola.immichwear.data.api.dto.SearchAssetResponse
import fi.nikosavola.immichwear.data.api.dto.SearchMetadataResponse
import fi.nikosavola.immichwear.data.api.dto.ServerVersionResponse
import fi.nikosavola.immichwear.data.api.dto.SmartSearchRequest
import fi.nikosavola.immichwear.data.api.dto.UpdateAssetRequest
import fi.nikosavola.immichwear.data.api.dto.UserDto
import fi.nikosavola.immichwear.data.api.immichJson
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.encodeToString
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

internal const val DEMO_KEY = "demo-key"
internal const val DEMO_EMAIL = "maria.lindqvist@example.org"

private const val PHOTOS = 100
private const val FIRST_OLD_PHOTO = 300
private const val OLD_PHOTOS = 40
private const val PREVIEW_PX = 480

/** An Immich server with a library of drawn photos, for looking at the app as its users see it. */
internal class DemoServer {
  private val server = MockWebServer()
  private val pictures = ConcurrentHashMap<String, Bitmap>()
  private val running = AtomicInteger()
  private val answers = AtomicInteger()

  /** How many requests were answered, or null while some are still waiting. */
  val answered: Int?
    get() = answers.get().takeIf { running.get() == 0 }

  /** Set to make the memories wait until the latch opens. */
  @Volatile var memoriesHold: CountDownLatch? = null

  /** Set to make every answer wait until the latch opens. */
  @Volatile var hold: CountDownLatch? = null

  /** Set to make every picture wait until the latch opens. */
  @Volatile var picturesHold: CountDownLatch? = null

  val favorites: MutableSet<String> = ConcurrentHashMap.newKeySet()
  val url: String
    get() = server.url("/").toString()

  @Volatile var isDown = false

  /** Set for pictures that the server hasn't made yet, while it answers everything else. */
  @Volatile var lacksPictures = false

  /** Set for a server whose machine learning is turned off. */
  @Volatile var lacksSearch = false

  private val newest: LocalDateTime = LocalDate.now().atTime(9, 41)
  val library: List<AssetDto> =
    List(PHOTOS) { index -> asset(index, newest.minusHours(index * 7L)) } +
      List(OLD_PHOTOS) { asset(FIRST_OLD_PHOTO + it, newest.minusYears(1).minusDays(it.toLong())) }

  /** What a search finds, which is in no order of time. */
  val beachPhotos: List<AssetDto> = listOf(70, 12, 41, 3, 88, 25).map(library::get)

  private val albums =
    listOf(
      AlbumDto("lapland", "Lapland with grandparents, winter 2025", 24, "photo-24"),
      AlbumDto("garden", "Garden", 9, "photo-20"),
      AlbumDto("recipes", "Recipes to try", 1, "photo-20"),
      AlbumDto("empty", "Kitchen renovation", 0),
    )

  private val memories =
    listOf(3 to 61, 7 to 82).map { (years, first) ->
      MemoryDto(
        MemoryDataDto(newest.year - years),
        List(4) {
          asset(PHOTOS + first + it, newest.minusYears(years.toLong()).plusHours(it.toLong()))
        },
      )
    }
  val memoryPhotos: List<AssetDto> = memories.flatMap { it.assets }

  /**
   * Hands Coil the pictures directly. Over HTTP they arrive at a random moment, and Robolectric
   * crashes in Android's ImageDecoder.
   */
  val photos = Interceptor { chain ->
    val id = chain.request.data.toString().substringAfter("assets/").substringBefore('/')
    // Pictures seen before are still in the app's cache.
    val isNew = !pictures.containsKey(id)
    if (isNew) picturesHold?.let { hold -> runInterruptible(Dispatchers.IO) { hold.await() } }
    if (isNew && (isDown || lacksPictures)) {
      ErrorResult(image = null, request = chain.request, throwable = IOException("no picture"))
    } else {
      val picture = pictures.getOrPut(id) { draw(id.removePrefix("photo-").toInt()) }
      SuccessResult(picture.asImage(), chain.request, DataSource.NETWORK)
    }
  }

  init {
    favorites += library.filterIndexed { index, _ -> index % 9 == 4 }.map { it.id }
    server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
          if (request.path.orEmpty().contains("/memories")) memoriesHold?.await()
          hold?.await()
          running.incrementAndGet()
          try {
            return if (isDown) MockResponse().setResponseCode(502) else answer(request)
          } finally {
            answers.incrementAndGet()
            running.decrementAndGet()
          }
        }
      }
    server.start()
  }

  fun stop() = server.shutdown()

  private fun answer(request: RecordedRequest): MockResponse {
    val path = request.requestUrl!!.encodedPath.removePrefix("/api/")
    val id = path.removePrefix("assets/").substringBefore('/')
    return when {
      request.getHeader("x-api-key") != DEMO_KEY -> MockResponse().setResponseCode(401)
      path == "server/version" -> json(ServerVersionResponse(major = 3, minor = 4, patch = 3))
      path == "users/me" -> json(UserDto(id = "u1", email = DEMO_EMAIL))
      path == "search/metadata" -> json(search(request.decode()))
      path == "search/smart" && lacksSearch -> MockResponse().setResponseCode(400)
      path == "search/smart" -> json(find(request.decode()))
      path == "albums" -> json(albums)
      path == "memories" -> json(memories)
      request.method == "PUT" -> setFavorite(id, request.decode<UpdateAssetRequest>().isFavorite)
      else -> json((library + memoryPhotos).first { it.id == id }.current().copy(exifInfo = EXIF))
    }
  }

  private fun setFavorite(id: String, isFavorite: Boolean): MockResponse {
    if (isFavorite) favorites += id else favorites -= id
    return MockResponse()
  }

  private inline fun <reified T> RecordedRequest.decode(): T =
    immichJson.decodeFromString(body.readUtf8())

  private fun search(request: MetadataSearchRequest): SearchMetadataResponse {
    val album = request.albumIds?.single()
    val all =
      when {
        request.isFavorite == true -> library.filter { it.id in favorites }
        album != null -> library.drop(20).take(albums.first { it.id == album }.assetCount)
        else -> library.filter { it.takenBefore(request.takenBefore) }
      }
    val page = request.page ?: 1
    val from = (page - 1) * request.size
    val items = all.drop(from).take(request.size).map { it.current() }
    val next = (page + 1).takeIf { from + request.size < all.size }
    return SearchMetadataResponse(SearchAssetResponse(items, next?.toString()))
  }

  private fun find(request: SmartSearchRequest): SearchMetadataResponse {
    val found = if ("beach" in request.query) beachPhotos else emptyList()
    return SearchMetadataResponse(SearchAssetResponse(found.map { it.current() }))
  }

  private fun AssetDto.takenBefore(limit: String?): Boolean {
    val taken = LocalDateTime.parse(localDateTime.removeSuffix("Z")).atZone(ZoneId.systemDefault())
    return limit == null || taken.toInstant() < Instant.parse(limit)
  }

  private fun AssetDto.current() = copy(isFavorite = id in favorites)

  private inline fun <reified T> json(body: T) =
    MockResponse()
      .setHeader("Content-Type", "application/json")
      .setBody(immichJson.encodeToString(body))

  private companion object {
    val EXIF =
      ExifInfoDto(
        make = "Google",
        model = "Pixel 8 Pro",
        lensModel = "Pixel 8 Pro back camera 6.9mm f/1.68",
        exifImageWidth = 4080,
        exifImageHeight = 3072,
        city = "Rovaniemi",
        country = "Finland",
        fileSizeInByte = 4_712_331,
        fNumber = 1.68,
        exposureTime = "1/250",
        iso = 64,
        focalLength = 6.9,
      )

    fun asset(index: Int, taken: LocalDateTime) =
      AssetDto(
        id = "photo-$index",
        type = if (index % 11 == 3) AssetTypeEnum.VIDEO else AssetTypeEnum.IMAGE,
        originalFileName = "PXL_%tY%<tm%<td_%<tH%<tM%<tS123.jpg".format(taken),
        localDateTime = "$taken:00.000Z",
      )

    /** A landscape with a sun and hills. Every third one is upright. */
    fun draw(index: Int): Bitmap {
      val isUpright = index % 3 == 1
      val width = if (isUpright) PREVIEW_PX * 3 / 4 else PREVIEW_PX
      val height = if (isUpright) PREVIEW_PX else PREVIEW_PX * 3 / 4
      val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
      val canvas = Canvas(image)
      val paint = Paint(Paint.ANTI_ALIAS_FLAG)
      val hue = index * 47f % 360
      val top = Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.95f))
      val bottom = Color.HSVToColor(floatArrayOf((hue + 40) % 360, 0.25f, 1f))
      paint.shader = LinearGradient(0f, 0f, 0f, height * 0.7f, top, bottom, Shader.TileMode.CLAMP)
      canvas.drawPaint(paint)
      paint.shader = null
      paint.color = Color.rgb(255, 245, 210)
      canvas.drawCircle(width * (0.2f + index % 5 * 0.15f), height * 0.3f, width * 0.08f, paint)
      for (hill in 0..2) {
        paint.color =
          Color.HSVToColor(floatArrayOf(90f + index % 4 * 15, 0.5f, 0.6f - hill * 0.15f))
        val x = width * (0.1f + (index + hill * 2) % 5 * 0.2f)
        canvas.drawOval(x - width, height * (0.6f + hill * 0.12f), x + width, height * 1.6f, paint)
      }
      return image
    }
  }
}
