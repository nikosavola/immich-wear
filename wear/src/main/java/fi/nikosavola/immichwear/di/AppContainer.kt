package fi.nikosavola.immichwear.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.wear.tiles.TileService
import coil3.ImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import fi.nikosavola.immichwear.data.AndroidKeystoreApiKeyCipher
import fi.nikosavola.immichwear.data.ApiKeyCipher
import fi.nikosavola.immichwear.data.AssetCache
import fi.nikosavola.immichwear.data.FileAssetCache
import fi.nikosavola.immichwear.data.ImmichRepository
import fi.nikosavola.immichwear.data.SettingsStore
import fi.nikosavola.immichwear.data.api.createImmichClients
import fi.nikosavola.immichwear.tile.ImmichTileService
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext

private const val SETTINGS_DATASTORE_FILE_NAME = "settings.preferences_pb"
private const val ASSET_CACHE_DIR_NAME = "asset_cache"

/**
 * Manual DI root: no Hilt/Koin. Built once by [fi.nikosavola.immichwear.ImmichApp] and handed down
 * to composables.
 *
 * @param context used to locate [Context.getFilesDir] and to build [imageLoader]; retained safely
 *   since in production this is always the [android.app.Application] instance, which lives for the
 *   whole process, never an Activity.
 * @param dataStore overridable so tests can reuse one DataStore instance across two [AppContainer]s
 *   or point it at a temp file; production always uses the default.
 * @param apiKeyCipher overridable because the real Android Keystore provider isn't available under
 *   Robolectric/JVM tests; production always uses the default.
 * @param assetCache overridable so tests can point it at a temp directory; production always uses
 *   the default, under [Context.getCacheDir] rather than [Context.getFilesDir] since this is a
 *   best-effort convenience cache the OS may clear under storage pressure, not durable state.
 */
class AppContainer(
  context: Context,
  dataStore: DataStore<Preferences> =
    PreferenceDataStoreFactory.create(
      // A partial write (e.g. battery death mid-write, a real watch scenario) would otherwise
      // leave a permanently corrupt file: every future read throws, crash-looping the app until
      // the user clears app data. Falling back to empty preferences instead just re-enters the
      // signed-out state.
      corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
      produceFile = { File(context.filesDir, SETTINGS_DATASTORE_FILE_NAME) },
    ),
  apiKeyCipher: ApiKeyCipher = AndroidKeystoreApiKeyCipher(),
  assetCache: AssetCache = FileAssetCache(File(context.cacheDir, ASSET_CACHE_DIR_NAME)),
) {
  private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

  val settingsStore: SettingsStore = SettingsStore(dataStore, apiKeyCipher)

  private val clients =
    createImmichClients(
      apiKey = settingsStore.apiKeySupplier,
      serverBaseUrl = settingsStore.serverUrlSupplier,
    )

  // SettingsStore's apiKeySupplier/serverUrlSupplier read in-memory mirrors that start null until
  // something reads `settings`. A cold start could otherwise send the first request with no
  // x-api-key header and against the unreachable placeholder host. ImmichRepository awaits this
  // once, up front, before its first settings-dependent call, removing the ordering dependency on
  // which screen/ViewModel happens to run first.
  val repository: ImmichRepository =
    ImmichRepository(
      clients.api,
      settingsStore,
      assetCache = assetCache,
      settingsPrimed = applicationScope.async { settingsStore.currentSettings() },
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
  }
}
