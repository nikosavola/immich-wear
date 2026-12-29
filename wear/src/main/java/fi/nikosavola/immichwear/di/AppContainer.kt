package fi.nikosavola.immichwear.di

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import androidx.wear.tiles.TileService
import coil3.ImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import fi.nikosavola.immichwear.data.AndroidKeystoreApiKeyCipher
import fi.nikosavola.immichwear.data.ApiKeyCipher
import fi.nikosavola.immichwear.data.FileAssetCache
import fi.nikosavola.immichwear.data.ImmichRepository
import fi.nikosavola.immichwear.data.SettingsStore
import fi.nikosavola.immichwear.data.api.createImmichClients
import fi.nikosavola.immichwear.tile.ImmichTileService
import fi.nikosavola.immichwear.tile.PhotoComplicationService
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SETTINGS_DATASTORE_FILE_NAME = "settings.preferences_pb"
private const val ASSET_CACHE_DIR_NAME = "asset_cache"

/**
 * Manual DI root: no Hilt/Koin. Built once by [fi.nikosavola.immichwear.ImmichApp] and handed down
 * to composables.
 *
 * @param context the [android.app.Application], which lives as long as the process.
 * @param apiKeyCipher overridable because the real Android Keystore provider isn't available under
 *   Robolectric/JVM tests; production always uses the default.
 */
class AppContainer(context: Context, apiKeyCipher: ApiKeyCipher = AndroidKeystoreApiKeyCipher()) {
  val settingsStore: SettingsStore =
    SettingsStore(
      PreferenceDataStoreFactory.create(
        // A partial write (e.g. battery death mid-write, a real watch scenario) would otherwise
        // leave a permanently corrupt file: every future read throws, crash-looping the app until
        // the user clears app data. Falling back to empty preferences instead just re-enters the
        // signed-out state.
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        produceFile = { File(context.filesDir, SETTINGS_DATASTORE_FILE_NAME) },
      ),
      apiKeyCipher,
    )

  private val clients = createImmichClients(settingsStore.accessSupplier)

  val repository: ImmichRepository =
    ImmichRepository(
      clients.api,
      settingsStore,
      FileAssetCache(File(context.cacheDir, ASSET_CACHE_DIR_NAME)),
      onAccountGone = { dropPhotosOutsideRepository(context) },
    )

  // Shares clients.okHttpClient (api-key header + dynamic base URL rewrite) with every thumbnail
  // request, so a Coil AsyncImage(model = thumbnailUrl(id, size)) call is authenticated for free
  // and never needs to know the live server URL - see ImmichEndpoints.
  val imageLoader: ImageLoader =
    ImageLoader.Builder(context)
      .components { add(OkHttpNetworkFetcherFactory(callFactory = { clients.okHttpClient })) }
      .build()

  // Images are cached under the same address for every server and account, so the next account
  // would be shown the last one's photos.
  private suspend fun dropPhotosOutsideRepository(context: Context) {
    imageLoader.memoryCache?.clear()
    withContext(Dispatchers.IO) { imageLoader.diskCache?.clear() }
    TileService.getUpdater(context).requestUpdate(ImmichTileService::class.java)
    PhotoComplicationService.requestUpdate(context)
  }
}
