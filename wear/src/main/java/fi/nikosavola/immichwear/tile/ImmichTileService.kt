package fi.nikosavola.immichwear.tile

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import coil3.BitmapImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.google.common.util.concurrent.ListenableFuture
import fi.nikosavola.immichwear.ImmichApp
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.data.ImmichError
import fi.nikosavola.immichwear.data.ImmichResult
import fi.nikosavola.immichwear.data.api.AssetThumbnailSize
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.data.api.thumbnailUrl
import fi.nikosavola.immichwear.di.AppContainer
import fi.nikosavola.immichwear.ui.detail.photoName
import fi.nikosavola.immichwear.ui.errorMessage
import fi.nikosavola.immichwear.ui.navigation.ImmichRoutes
import fi.nikosavola.immichwear.ui.requiresReconnect
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

// v1 scope: always a random photo from Favorites, falling back to the recent-photos timeline if
// the user has no favorites yet. Choosing a specific photo or a specific album is a natural
// follow-up that needs its own tile configuration surface - out of scope for this pass.
private val FRESHNESS_INTERVAL_MILLIS = TimeUnit.HOURS.toMillis(1)
private const val TILE_IMAGE_SIZE_PX = 300
private const val PHOTO_RESOURCE_ID_PREFIX = "photo:"

// The server's thumbnail isn't guaranteed to be square, and the tile's InlineImageResource has one
// fixed width/height, so crop to the largest centered square (a "zoomed to fill" crop, not a
// stretch).
// Crop and scale in one pass so no unscaled intermediate crop is allocated.
internal fun centerCropSquareScaled(bitmap: Bitmap, sizePx: Int): Bitmap {
  val side = minOf(bitmap.width, bitmap.height)
  val x = (bitmap.width - side) / 2
  val y = (bitmap.height - side) / 2
  val scale = sizePx.toFloat() / side
  val matrix = Matrix().apply { setScale(scale, scale) }
  return Bitmap.createBitmap(bitmap, x, y, side, side, matrix, true)
}

/**
 * A swipeable Tile surface showing a random favorited photo (or, absent any favorites, a random
 * recent photo). Bound on demand by the system, possibly with the main app process already evicted,
 * so settings and photos are always read fresh here rather than trusted from any in-memory
 * ViewModel.
 */
class ImmichTileService : TileService() {
  // SupervisorJob: an exception from one request's coroutine must not cancel this scope's
  // Job and silently take every subsequent tile refresh down with it.
  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  private val appContainer: AppContainer
    get() = (applicationContext as ImmichApp).appContainer

  override fun onTileRequest(
    requestParams: RequestBuilders.TileRequest,
  ): ListenableFuture<TileBuilders.Tile> = future { buildTile(appContainer) }

  override fun onTileResourcesRequest(
    requestParams: RequestBuilders.ResourcesRequest,
  ): ListenableFuture<ResourceBuilders.Resources> = future {
    buildResources(appContainer, requestParams.version)
  }

  private fun <T> future(build: suspend () -> T): ListenableFuture<T> {
    val future = CompletableListenableFuture<T>()
    // LAZY, plus wiring future.onCancel before starting: guarantees the Job is assigned before the
    // coroutine body can run, so a cancel() racing the launch can never see a null job.
    val job =
      serviceScope.launch(start = CoroutineStart.LAZY) {
        try {
          future.set(build())
        } catch (e: CancellationException) {
          throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
          // Deliberately generic: building can throw from OkHttp/Coil decoding, from the
          // protolayout builders, or from anything else in its call graph, and any of those must
          // complete the future exceptionally rather than escape this launch and crash the whole
          // app process from a background tile refresh.
          future.setException(e)
        }
      }
    future.onCancel = { job.cancel() }
    job.start()
    return future
  }

  override fun onDestroy() {
    serviceScope.cancel()
    super.onDestroy()
  }

  // Knows the photo from the version alone, because the system can ask another instance of this
  // service than the one that built the tile, even in a new process.
  internal suspend fun buildResources(
    appContainer: AppContainer,
    version: String,
  ): ResourceBuilders.Resources {
    val resources = ResourceBuilders.Resources.Builder().setVersion(version)
    if (version.startsWith(PHOTO_RESOURCE_ID_PREFIX)) {
      // The image loader only knows the server and its key once the settings were read.
      val _ = appContainer.settingsStore.currentSettings()
      val photo = loadThumbnail(appContainer, version.removePrefix(PHOTO_RESOURCE_ID_PREFIX))
      if (photo != null) {
        val square = centerCropSquareScaled(photo, TILE_IMAGE_SIZE_PX)
        resources.addIdToImageMapping(
          version,
          inlineImage(toRgb565Bytes(square), TILE_IMAGE_SIZE_PX),
        )
      }
    }
    return resources.build()
  }

  internal suspend fun buildTile(appContainer: AppContainer): TileBuilders.Tile {
    val settings = appContainer.settingsStore.currentSettings()
    if (settings.serverUrl == null || settings.apiKey == null) {
      val message = getString(R.string.home_not_connected)
      return tile(messageLayout(this, message, startDestination = ImmichRoutes.SETTINGS))
    }
    return when (val picked = pickRandomAsset(appContainer)) {
      is ImmichResult.Success -> assetTile(appContainer, picked.value)
      is ImmichResult.Failure -> errorTile(picked.error)
    }
  }

  private fun tile(
    layout: LayoutElementBuilders.LayoutElement,
    resourcesVersion: String = "",
  ): TileBuilders.Tile =
    TileBuilders.Tile.Builder()
      .setResourcesVersion(resourcesVersion)
      .setFreshnessIntervalMillis(FRESHNESS_INTERVAL_MILLIS)
      .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout))
      .build()

  private suspend fun assetTile(appContainer: AppContainer, asset: AssetDto?): TileBuilders.Tile =
    when {
      asset == null -> {
        tile(messageLayout(this, getString(R.string.timeline_empty)))
      }
      loadThumbnail(appContainer, asset.id) == null -> {
        tile(messageLayout(this, getString(R.string.error_offline)))
      }
      else -> {
        val resourceId = "$PHOTO_RESOURCE_ID_PREFIX${asset.id}"
        tile(
          photoLayout(
            this,
            resourceId,
            description = photoName(this, asset),
            startDestination =
              if (asset.isFavorite) {
                ImmichRoutes.assetDetailFromFavorites(asset.id)
              } else {
                ImmichRoutes.assetDetailFromTimeline(asset.id)
              },
          ),
          resourcesVersion = resourceId,
        )
      }
    }

  private fun errorTile(error: ImmichError): TileBuilders.Tile =
    tile(
      messageLayout(
        this,
        errorMessage(this, error),
        startDestination = ImmichRoutes.SETTINGS.takeIf { requiresReconnect(error) },
      ),
    )

  // Null for an empty library.
  private suspend fun pickRandomAsset(appContainer: AppContainer): ImmichResult<AssetDto?> {
    val favorites = appContainer.repository.favorites()
    if (favorites is ImmichResult.Success && favorites.value.items.isNotEmpty()) {
      return ImmichResult.Success(favorites.value.items.random())
    }
    return when (val recent = appContainer.repository.timeline()) {
      is ImmichResult.Success -> ImmichResult.Success(recent.value.items.randomOrNull())
      is ImmichResult.Failure -> recent
    }
  }

  private suspend fun loadThumbnail(appContainer: AppContainer, assetId: String): Bitmap? {
    val request =
      ImageRequest.Builder(this).data(thumbnailUrl(assetId, AssetThumbnailSize.THUMBNAIL)).build()
    val result = appContainer.imageLoader.execute(request)
    return ((result as? SuccessResult)?.image as? BitmapImage)?.bitmap
  }

  /**
   * Minimal settable [ListenableFuture]: this module only has Guava's API-only `listenablefuture`
   * artifact on its classpath, not the full Guava library that ships
   * [com.google.common.util.concurrent.SettableFuture], so bridging a suspend result into
   * TileService's Future-based contract needs a small local implementation instead. Backed by
   * [CompletableFuture] rather than reinventing listener bookkeeping.
   */
  private class CompletableListenableFuture<T> : ListenableFuture<T> {
    private val delegate = CompletableFuture<T>()

    // Set by the caller right after construction, before this future is returned to the system:
    // lets cancel() actually stop the in-flight coroutine doing the real work, not just the
    // CompletableFuture wrapper around it.
    var onCancel: () -> Unit = {}

    fun set(value: T) {
      delegate.complete(value)
    }

    fun setException(t: Throwable) {
      delegate.completeExceptionally(t)
    }

    override fun addListener(listener: Runnable, executor: Executor) {
      delegate.whenCompleteAsync({ _, _ -> listener.run() }, executor)
    }

    override fun cancel(mayInterruptIfRunning: Boolean): Boolean {
      val cancelled = delegate.cancel(mayInterruptIfRunning)
      if (cancelled) onCancel()
      return cancelled
    }

    override fun isCancelled(): Boolean = delegate.isCancelled

    override fun isDone(): Boolean = delegate.isDone

    override fun get(): T = delegate.get()

    override fun get(timeout: Long, unit: TimeUnit): T = delegate.get(timeout, unit)
  }
}
