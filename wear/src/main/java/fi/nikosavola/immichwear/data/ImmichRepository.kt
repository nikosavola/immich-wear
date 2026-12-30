package fi.nikosavola.immichwear.data

import fi.nikosavola.immichwear.data.api.ImmichApi
import fi.nikosavola.immichwear.data.api.ServerAccess
import fi.nikosavola.immichwear.data.api.createImmichClients
import fi.nikosavola.immichwear.data.api.dto.AlbumDto
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.data.api.dto.AssetStatsResponseDto
import fi.nikosavola.immichwear.data.api.dto.MemoryDto
import fi.nikosavola.immichwear.data.api.dto.MetadataSearchRequest
import fi.nikosavola.immichwear.data.api.dto.SmartSearchRequest
import fi.nikosavola.immichwear.data.api.dto.UpdateAssetRequest
import fi.nikosavola.immichwear.data.api.dto.UserDto
import fi.nikosavola.immichwear.data.api.dto.VISIBILITY_TIMELINE
import fi.nikosavola.immichwear.data.api.hasScheme
import fi.nikosavola.immichwear.data.api.normalizeServerUrl
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.nonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import retrofit2.HttpException

private const val HTTP_BAD_REQUEST = 400
private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_SERVER_ERROR = 500

// Small enough that a single page renders quickly on a watch radio, large enough that scrolling
// to the bottom of the first page is uncommon.
internal const val TIMELINE_PAGE_SIZE = 30

// The server ranks every photo it has, and the later ones have nothing to do with the words.
internal const val LAST_SEARCH_PAGE = 3

/**
 * One page of the recent-photos timeline. [nextPage] is null when there is nothing more to load.
 */
data class TimelinePage(val items: List<AssetDto>, val nextPage: Int?)

data class FavoriteUpdate(val assetId: String, val isFavorite: Boolean)

/**
 * The single repository for Immich data: wraps [api] with settings-backed server address/identity.
 * Every public function returns [ImmichResult] instead of throwing for the expected failure modes
 * (auth, offline, parse). A cancelled caller still sees the cancellation, which is none of the
 * exceptions that [runCatchingImmich] turns into failures.
 *
 * [onAccountGone] runs once the account is signed out or replaced, to drop its photos elsewhere.
 *
 * [assetCache] backs [timeline] and [favorites] with a disk-based offline fallback for their first
 * page only - see [cachedFirstPage].
 */
class ImmichRepository(
  private val api: ImmichApi,
  private val settingsStore: SettingsStore,
  private val assetCache: AssetCache,
  private val onAccountGone: suspend () -> Unit = {},
) {
  // Counts the accounts, guarded by cacheLock. A fetch remembers the one it started in, and its
  // answer is only saved while that is still the current one.
  private var cacheGeneration = 0

  // Held while the account changes, so nobody reads or saves the last one's photos in between.
  // Never held across a fetch, so that requests of different screens don't wait for each other.
  private val cacheLock = Mutex()

  private val sharedAlbums = SharedAlbums(api)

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
    val probe = createImmichClients { ServerAccess(serverUrl, apiKey) }
    val userResult = runCatchingImmich { probe.api.getCurrentUser() }
    if (userResult is ImmichResult.Success) {
      changeAccount { settingsStore.save(serverUrl, apiKey, userResult.value.email) }
    }
    return userResult
  }

  suspend fun signOut() = changeAccount { settingsStore.clear() }

  // Not cancellable: leaving the screen halfway would keep the photos of the last account.
  private suspend fun changeAccount(change: suspend () -> Unit) = nonCancellable {
    cacheLock.withLock {
      cacheGeneration++
      // Before the change, or an app that is closed in between leaves them to the new account.
      assetCache.clear()
      favoriteChanges.clear()
      change()
    }
    onAccountGone()
  }

  /**
   * Fetches one page of the recent-photos timeline, newest first. [page] is the opaque page number
   * from a previous [TimelinePage.nextPage]; null fetches the first page. With [until] the list
   * starts at the last photo of that day.
   *
   * The first page of the whole timeline is cached to disk on success and served back (with
   * [ImmichResult.Success.fromCache] set) if the live fetch fails while offline - see
   * [cachedFirstPage].
   */
  suspend fun timeline(page: Int? = null, until: LocalDate? = null): ImmichResult<TimelinePage> {
    if (until == null) {
      return cachedFirstPage(CachedList.TIMELINE, page) {
        search(page, visibility = VISIBILITY_TIMELINE)
      }
    }
    val endOfDay = until.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant()
    return search(page, takenBefore = "$endOfDay", visibility = VISIBILITY_TIMELINE)
  }

  private suspend fun search(
    page: Int?,
    albumIds: List<String>? = null,
    isFavorite: Boolean? = null,
    takenBefore: String? = null,
    visibility: String? = null,
  ): ImmichResult<TimelinePage> = configured {
    val request =
      MetadataSearchRequest(
        size = TIMELINE_PAGE_SIZE,
        albumIds = albumIds,
        page = page,
        isFavorite = isFavorite,
        takenBefore = takenBefore,
        visibility = visibility,
      )
    val found = api.searchMetadata(request).assets
    TimelinePage(items = found.items, nextPage = found.nextPage?.toIntOrNull())
  }

  /**
   * The newest asset, or null for an empty library. Asks the server for a single item instead of a
   * full [timeline] page. Never writes the timeline cache, since a one-item page would clobber the
   * full first page; when offline it reads the cached first page's head instead.
   */
  suspend fun latestAsset(): ImmichResult<AssetDto?> {
    val result = configured {
      val request = MetadataSearchRequest(size = 1, visibility = VISIBILITY_TIMELINE)
      api.searchMetadata(request).assets.items.firstOrNull()
    }
    if (result is ImmichResult.Failure && result.error.looksOffline) {
      val cached = cacheLock.withLock { assetCache.load(CachedList.TIMELINE) }?.firstOrNull()
      if (cached != null) return ImmichResult.Success(cached, fromCache = true)
    }
    return result
  }

  suspend fun albums(): ImmichResult<List<AlbumDto>> = configured { sharedAlbums.list() }

  /**
   * Fetches one page of an album's assets, newest first, with the same search as [timeline]. The
   * server doesn't return them with the album since version 3.
   */
  suspend fun albumAssets(albumId: String, page: Int? = null): ImmichResult<TimelinePage> {
    val search = suspend { search(page, albumIds = listOf(albumId)) }
    return if (page == null) sharedAlbums.firstPhotos(albumId, search) else search()
  }

  /** Fetches one page of favorited assets, newest first. Cached like [timeline]. */
  suspend fun favorites(page: Int? = null): ImmichResult<TimelinePage> =
    cachedFirstPage(CachedList.FAVORITES, page) { search(page, isFavorite = true) }

  /** Fetches one page of the photos that look like [description], the closest first. */
  suspend fun photosLike(description: String, page: Int? = null): ImmichResult<TimelinePage> {
    val request =
      SmartSearchRequest(
        query = description,
        size = TIMELINE_PAGE_SIZE,
        page = page,
        language = Locale.getDefault().toLanguageTag(),
      )
    val result = configured {
      val found = api.searchSmart(request).assets
      val nextPage = found.nextPage?.toIntOrNull()?.takeIf { it <= LAST_SEARCH_PAGE }
      TimelinePage(items = found.items, nextPage = nextPage)
    }
    val isTurnedOff = result == ImmichResult.Failure(ImmichError.Http(HTTP_BAD_REQUEST))
    return if (isTurnedOff) ImmichResult.Failure(ImmichError.SearchTurnedOff) else result
  }

  /**
   * Today's "on this day" memories - one entry per past year with a match, each carrying its own
   * assets. Not paginated: the server returns the whole day's set in one response.
   */
  suspend fun memories(): ImmichResult<List<MemoryDto>> {
    val generation = cacheLock.withLock { cacheGeneration }
    val result = configured { api.getMemories(LocalDate.now().toString()) }
    if (result is ImmichResult.Success) {
      val first = result.value.firstNotNullOfOrNull { it.assets.firstOrNull() }
      updateCache(CachedList.MEMORIES, listOfNotNull(first), generation)
    }
    return result
  }

  /** Whether there were memories the last time they were asked for. */
  suspend fun expectsMemories(): Boolean =
    cacheLock.withLock { assetCache.load(CachedList.MEMORIES) } != null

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
    // Also gives them to [api], which can't wait for them.
    val settings = settingsStore.currentSettings()
    if (settings.serverUrl == null || settings.apiKey == null) {
      return ImmichResult.Failure(ImmichError.NotConfigured)
    }
    return runCatchingImmich(block)
  }

  // Only the first page is ever cached or falls back: a failed load-more should not silently rewind
  // the grid to stale cached content the user has already scrolled past. A cache hit forces
  // TimelinePage.nextPage to null, since a cached page can't be paginated further.
  private suspend fun cachedFirstPage(
    list: CachedList,
    page: Int?,
    fetch: suspend () -> ImmichResult<TimelinePage>,
  ): ImmichResult<TimelinePage> {
    if (page != null && page > 1) return fetch()
    val generation = cacheLock.withLock { cacheGeneration }
    val result = fetch()
    if (result is ImmichResult.Success) updateCache(list, result.value.items, generation)
    val isOffline = result is ImmichResult.Failure && result.error.looksOffline
    val cached = if (isOffline) cacheLock.withLock { assetCache.load(list) } else null
    return cached?.let { ImmichResult.Success(TimelinePage(it, nextPage = null), fromCache = true) }
      ?: result
  }

  // An empty list removes the entry, or an account whose favorites are all gone would get them back
  // while offline, without the message and the retry of a real failure.
  private suspend fun updateCache(list: CachedList, items: List<AssetDto>, generation: Int) =
    cacheLock.withLock {
      when {
        generation != cacheGeneration -> Unit
        items.isEmpty() -> assetCache.remove(list)
        else -> assetCache.save(list, items)
      }
    }
}

// Without a scheme in what was typed, https is only a guess.
private fun hintAtHttp(result: ImmichResult<UserDto>, typedUrl: String): ImmichResult<UserDto> =
  when {
    hasScheme(typedUrl) -> result
    result == ImmichResult.Failure(ImmichError.Offline) -> ImmichResult.Failure(ImmichError.NoHttps)
    else -> result
  }

internal suspend fun <T> runCatchingImmich(block: suspend () -> T): ImmichResult<T> =
  try {
    ImmichResult.Success(block())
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
