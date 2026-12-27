package fi.nikosavola.immichwear.data

import fi.nikosavola.immichwear.data.api.ImmichApi
import fi.nikosavola.immichwear.data.api.createImmichClients
import fi.nikosavola.immichwear.data.api.dto.AlbumDto
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.data.api.dto.AssetStatsResponseDto
import fi.nikosavola.immichwear.data.api.dto.MemoryDto
import fi.nikosavola.immichwear.data.api.dto.MetadataSearchRequest
import fi.nikosavola.immichwear.data.api.dto.SearchAssetResponse
import fi.nikosavola.immichwear.data.api.dto.UpdateAssetRequest
import fi.nikosavola.immichwear.data.api.dto.UserDto
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.nonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import retrofit2.HttpException

private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_SERVER_ERROR = 500

// Small enough that a single page renders quickly on a watch radio, large enough that scrolling
// to the bottom of the first page is uncommon.
internal const val TIMELINE_PAGE_SIZE = 30

/**
 * One page of the recent-photos timeline. [nextPage] is null when there is nothing more to load.
 */
data class TimelinePage(val items: List<AssetDto>, val nextPage: Int?)

data class FavoriteUpdate(val assetId: String, val isFavorite: Boolean)

/**
 * The single repository for Immich data: wraps [api] with settings-backed server address/identity.
 * Every public function returns [ImmichResult] instead of throwing for the expected failure modes
 * (auth, offline, parse). Coroutine cancellation is the one exception: every catch block below
 * rethrows [CancellationException] before anything else, so a cancelled caller sees cancellation,
 * not a wrapped "offline" failure.
 *
 * [settingsPrimed] is awaited before every request that depends on settings, so a cold start can't
 * race [api]'s synchronous credential suppliers - see [fi.nikosavola.immichwear.di.AppContainer].
 * Defaults to an already-completed value for callers (mainly tests) that don't need to prime
 * anything.
 *
 * [onAccountGone] runs once the account is signed out or replaced, to drop its photos elsewhere.
 *
 * [assetCache] backs [timeline] and [favorites] with a disk-based offline fallback for their first
 * page only - see [cachedFirstPage]. Defaults to [NoOpAssetCache] for callers that don't need one.
 */
class ImmichRepository(
  private val api: ImmichApi,
  private val settingsStore: SettingsStore,
  private val assetCache: AssetCache = NoOpAssetCache,
  private val settingsPrimed: Deferred<Settings> = CompletableDeferred(Settings()),
  private val onAccountGone: suspend () -> Unit = {},
) {
  // Counts the accounts, guarded by cacheLock. A fetch remembers the one it started in, and its
  // answer is only saved while that is still the current one.
  private var cacheGeneration = 0

  // Held while the account changes, so nobody reads or saves the last one's photos in between.
  // Never held across a fetch, so that requests of different screens don't wait for each other.
  private val cacheLock = Mutex()

  private val favoriteChanges = ConcurrentHashMap<String, Boolean>()

  private val mutableFavoriteUpdates = MutableSharedFlow<FavoriteUpdate>()

  /** Every favorite that this app sets or removes, for lists that were fetched before. */
  val favoriteUpdates: SharedFlow<FavoriteUpdate> = mutableFavoriteUpdates.asSharedFlow()

  /**
   * Validates [serverUrlInput] and [apiKey] with `GET /users/me` against a throwaway client before
   * persisting anything, so a rejected or offline attempt never touches [settingsStore].
   */
  suspend fun connect(serverUrlInput: String, apiKey: String): ImmichResult<UserDto> {
    val normalizedUrl = normalizeServerUrl(serverUrlInput)
    // A phone-clipboard paste routinely carries a trailing newline.
    val trimmedApiKey = apiKey.trim()
    return when {
      normalizedUrl == null -> ImmichResult.Failure(ImmichError.InvalidServerUrl)
      // OkHttp throws on its own thread for a header with any other character, which kills the app.
      trimmedApiKey.any { it !in '!'..'~' } -> ImmichResult.Failure(ImmichError.Unauthorized)
      else -> hintAtHttp(connectTo(normalizedUrl, trimmedApiKey), serverUrlInput)
    }
  }

  private suspend fun connectTo(serverUrl: String, apiKey: String): ImmichResult<UserDto> {
    val probe = createImmichClients(apiKey = { apiKey }, serverBaseUrl = { serverUrl })
    val userResult = runCatchingImmich { probe.api.getCurrentUser() }
    if (userResult is ImmichResult.Success) {
      changeAccount { settingsStore.save(serverUrl, apiKey, userResult.value.email) }
    }
    return userResult
  }

  // Without a scheme in what was typed, https is only a guess.
  private fun hintAtHttp(result: ImmichResult<UserDto>, typedUrl: String): ImmichResult<UserDto> =
    when {
      hasScheme(typedUrl) -> result
      result == ImmichResult.Failure(ImmichError.Offline) ->
        ImmichResult.Failure(ImmichError.NoHttps)
      else -> result
    }

  suspend fun signOut() = changeAccount { settingsStore.clear() }

  // Not cancellable: leaving the screen halfway would keep the photos of the last account.
  private suspend fun changeAccount(change: suspend () -> Unit) = nonCancellable {
    cacheLock.withLock {
      change()
      cacheGeneration++
      assetCache.clear()
      favoriteChanges.clear()
    }
    onAccountGone()
  }

  private suspend fun currentGeneration(): Int = cacheLock.withLock { cacheGeneration }

  private suspend fun loadCached(key: String): List<AssetDto>? = cacheLock.withLock {
    assetCache.load(key)
  }

  /**
   * Fetches one page of the recent-photos timeline, newest first. [page] is the opaque page number
   * from a previous [TimelinePage.nextPage]; null fetches the first page.
   *
   * The first page is cached to disk on success and served back (with
   * [ImmichResult.Success.fromCache] set) if the live fetch fails while offline - see
   * [cachedFirstPage].
   */
  suspend fun timeline(page: Int? = null): ImmichResult<TimelinePage> =
    cachedFirstPage(cacheKey = TIMELINE_CACHE_KEY, page = page) {
      configured {
        api
          .searchMetadata(MetadataSearchRequest(size = TIMELINE_PAGE_SIZE, page = page))
          .assets
          .toTimelinePage()
      }
    }

  /**
   * The newest asset, or null for an empty library. Asks the server for a single item instead of a
   * full [timeline] page. Never writes the timeline cache, since a one-item page would clobber the
   * full first page; when offline it reads the cached first page's head instead.
   */
  suspend fun latestAsset(): ImmichResult<AssetDto?> {
    val result = configured {
      api.searchMetadata(MetadataSearchRequest(size = 1)).assets.items.firstOrNull()
    }
    if (result is ImmichResult.Failure && result.error.looksOffline) {
      val cached = loadCached(TIMELINE_CACHE_KEY)?.firstOrNull()
      if (cached != null) return ImmichResult.Success(cached, fromCache = true)
    }
    return result
  }

  suspend fun albums(): ImmichResult<List<AlbumDto>> = configured { api.getAlbums() }

  /**
   * Fetches one page of an album's assets, newest first. The album-by-id endpoint does not return
   * assets inline on this server version, so this scopes the same search used by [timeline] with
   * `albumIds`.
   */
  suspend fun albumAssets(albumId: String, page: Int? = null): ImmichResult<TimelinePage> =
    configured {
      api
        .searchMetadata(
          MetadataSearchRequest(size = TIMELINE_PAGE_SIZE, albumIds = listOf(albumId), page = page),
        )
        .assets
        .toTimelinePage()
    }

  /** Fetches one page of favorited assets, newest first. Cached like [timeline]. */
  suspend fun favorites(page: Int? = null): ImmichResult<TimelinePage> =
    cachedFirstPage(cacheKey = FAVORITES_CACHE_KEY, page = page) {
      configured {
        api
          .searchMetadata(
            MetadataSearchRequest(size = TIMELINE_PAGE_SIZE, isFavorite = true, page = page),
          )
          .assets
          .toTimelinePage()
      }
    }

  /**
   * Today's "on this day" memories - one entry per past year with a match, each carrying its own
   * assets. Not paginated: the server returns the whole day's set in one response.
   */
  suspend fun memories(): ImmichResult<List<MemoryDto>> {
    val generationBeforeFetch = currentGeneration()
    val result = configured { api.getMemories(LocalDate.now().toString()) }
    if (result is ImmichResult.Success) {
      val first = result.value.firstNotNullOfOrNull { it.assets.firstOrNull() }
      cacheLock.withLock {
        if (cacheGeneration == generationBeforeFetch) {
          if (first != null) {
            assetCache.save(MEMORIES_CACHE_KEY, listOf(first))
          } else {
            assetCache.remove(MEMORIES_CACHE_KEY)
          }
        }
      }
    }
    return result
  }

  /** Whether there were memories the last time they were asked for. */
  suspend fun expectsMemories(): Boolean = loadCached(MEMORIES_CACHE_KEY) != null

  /** Library-wide photo/video counts, e.g. for the companion phone app's post-login summary. */
  suspend fun assetStatistics(): ImmichResult<AssetStatsResponseDto> = configured {
    api.getAssetStatistics()
  }

  /** Fetches full metadata for one asset, including its current favorite state. */
  suspend fun asset(assetId: String): ImmichResult<AssetDto> = configured {
    api.getAssetInfo(assetId)
  }

  suspend fun setFavorite(assetId: String, isFavorite: Boolean): ImmichResult<Unit> {
    val result = configured { api.updateAsset(assetId, UpdateAssetRequest(isFavorite)) }
    if (result is ImmichResult.Success) {
      favoriteChanges[assetId] = isFavorite
      mutableFavoriteUpdates.emit(FavoriteUpdate(assetId, isFavorite))
    }
    return result
  }

  /** Brings an [asset] from a list that was fetched earlier up to date with [setFavorite]. */
  fun withFavoriteChange(asset: AssetDto): AssetDto =
    favoriteChanges[asset.id]?.let { asset.copy(isFavorite = it) } ?: asset

  private suspend fun <T> configured(block: suspend () -> T): ImmichResult<T> {
    val _ = settingsPrimed.await()
    val settings = settingsStore.currentSettings()
    if (settings.serverUrl == null || settings.apiKey == null) {
      return ImmichResult.Failure(ImmichError.NotConfigured)
    }
    return runCatchingImmich(block)
  }

  // Only the first page (page == null) is ever cached or falls back: a failed load-more should
  // not silently rewind the grid to stale cached content the user has already scrolled past. A
  // cache hit forces TimelinePage.nextPage to null, since a cached page can't be paginated further.
  // An empty page is never saved but instead invalidates any existing entry (e.g. every favorite
  // got removed), and an empty (or missing) cache is always treated as a miss: an account with
  // zero favorites would otherwise "successfully" fall back to a stale non-empty list while
  // offline, hiding both the offline indicator and the retry action a real failure gets.
  private suspend fun cachedFirstPage(
    cacheKey: String,
    page: Int?,
    fetch: suspend () -> ImmichResult<TimelinePage>,
  ): ImmichResult<TimelinePage> {
    if (page != null && page > 1) return fetch()
    val generationBeforeFetch = currentGeneration()
    val result = fetch()
    return when {
      result is ImmichResult.Success -> {
        cacheLock.withLock {
          if (cacheGeneration == generationBeforeFetch) {
            if (result.value.items.isNotEmpty()) {
              assetCache.save(cacheKey, result.value.items)
            } else {
              // An authoritative "there's nothing here" must invalidate whatever was cached
              // before (e.g. every favorite got removed) - otherwise a later offline fallback
              // would resurrect items the server has already told us are gone.
              assetCache.remove(cacheKey)
            }
          }
        }
        result
      }
      result is ImmichResult.Failure && result.error.looksOffline -> {
        val cached = loadCached(cacheKey)?.takeIf { it.isNotEmpty() }
        if (cached != null) {
          ImmichResult.Success(TimelinePage(items = cached, nextPage = null), fromCache = true)
        } else {
          result
        }
      }
      else -> {
        result
      }
    }
  }

  private companion object {
    const val TIMELINE_CACHE_KEY = "timeline"
    const val MEMORIES_CACHE_KEY = "memories"
    const val FAVORITES_CACHE_KEY = "favorites"
  }
}

internal suspend fun <T> runCatchingImmich(block: suspend () -> T): ImmichResult<T> =
  try {
    ImmichResult.Success(block())
  } catch (e: CancellationException) {
    // Coroutine cancellation must propagate, never be swallowed as an API failure.
    throw e
  } catch (e: HttpException) {
    ImmichResult.Failure(httpError(e.code()))
  } catch (e: SerializationException) {
    ImmichResult.Failure(ImmichError.ParseError)
  } catch (e: IOException) {
    ImmichResult.Failure(ImmichError.Offline)
  }

internal fun httpError(code: Int): ImmichError =
  if (code == HTTP_UNAUTHORIZED) ImmichError.Unauthorized else ImmichError.Http(code)

// Besides an outright transport failure, a self-hosted server behind a flaky reverse proxy
// returning 5xx is, in practice, indistinguishable from "unreachable" to the person looking at it
// - both get the same offline-cache fallback and caption.
private val ImmichError.looksOffline: Boolean
  get() {
    val isServerError = this is ImmichError.Http && code >= HTTP_SERVER_ERROR
    return this == ImmichError.Offline || isServerError
  }

private fun SearchAssetResponse.toTimelinePage() =
  TimelinePage(items = items, nextPage = nextPage?.toIntOrNull())
