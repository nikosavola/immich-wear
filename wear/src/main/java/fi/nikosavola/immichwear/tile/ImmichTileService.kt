package fi.nikosavola.immichwear.tile

import android.graphics.Bitmap
import androidx.concurrent.futures.SuspendToFutureAdapter
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import fi.nikosavola.immichwear.ImmichApp
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.data.ImmichError
import fi.nikosavola.immichwear.data.ImmichResult
import fi.nikosavola.immichwear.data.api.AssetThumbnailSize
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.di.AppContainer
import fi.nikosavola.immichwear.ui.detail.photoName
import fi.nikosavola.immichwear.ui.errorMessage
import fi.nikosavola.immichwear.ui.navigation.ImmichRoutes
import fi.nikosavola.immichwear.ui.requiresReconnect
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

// v1 scope: always a random photo from Favorites, falling back to the recent-photos timeline if
// the user has no favorites yet. Choosing a specific photo or a specific album is a natural
// follow-up that needs its own tile configuration surface - out of scope for this pass.
private val FRESHNESS_INTERVAL_MILLIS = TimeUnit.HOURS.toMillis(1)
private const val TILE_IMAGE_SIZE_PX = 300
private const val PHOTO_RESOURCE_ID_PREFIX = "photo:"

/**
 * A swipeable Tile surface showing a random favorited photo (or, absent any favorites, a random
 * recent photo). Bound on demand by the system, possibly with the main app process already evicted,
 * so settings and photos are always read fresh here rather than trusted from any in-memory
 * ViewModel.
 */
class ImmichTileService : TileService() {
  // A request that fails must not cancel the later ones.
  private val serviceJob = SupervisorJob()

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

  // Not on the main thread, and only as long as the service.
  private fun <T> future(build: suspend () -> T): ListenableFuture<T> =
    SuspendToFutureAdapter.launchFuture(Dispatchers.IO + serviceJob) { build() }

  override fun onDestroy() {
    serviceJob.cancel()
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
      val photo = loadPhoto(appContainer, version.removePrefix(PHOTO_RESOURCE_ID_PREFIX))
      if (photo != null) {
        resources.addIdToImageMapping(
          version,
          inlineImage(toRgb565Bytes(photo), TILE_IMAGE_SIZE_PX),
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
    return when (val picked = appContainer.repository.randomPhoto()) {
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
      loadPhoto(appContainer, asset.id) == null -> {
        tile(messageLayout(this, getString(R.string.error_offline)))
      }
      else -> {
        val resourceId = "$PHOTO_RESOURCE_ID_PREFIX${asset.id}"
        tile(
          photoLayout(
            this,
            resourceId,
            description = photoName(this, asset),
            startDestination = routeOf(asset),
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

  private suspend fun loadPhoto(appContainer: AppContainer, assetId: String): Bitmap? =
    appContainer.loadSquare(this, assetId, AssetThumbnailSize.THUMBNAIL, TILE_IMAGE_SIZE_PX)
}
