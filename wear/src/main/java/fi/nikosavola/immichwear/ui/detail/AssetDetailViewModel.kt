package fi.nikosavola.immichwear.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.nikosavola.immichwear.data.ImmichRepository
import fi.nikosavola.immichwear.data.ImmichResult
import fi.nikosavola.immichwear.data.TimelinePage
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.ui.timeline.TimelineUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// How many photos before the last loaded one the next page is requested.
private const val LOAD_MORE_DISTANCE = 6

private const val FIRST_PAGE = 1

// Not the name of the route's own argument, which the saved state starts with.
private const val SETTLED_ID_KEY = "settledId"

/**
 * Pages through [shown], the list that the asset was opened from, so the viewer opens at once and
 * at any depth of it. After the process was recreated there is none, and the list is fetched again.
 * The photo on screen outlives the process in [savedState].
 */
class AssetDetailViewModel(
  private val repository: ImmichRepository,
  private val openedId: String,
  private val fetchPage: suspend (page: Int?) -> ImmichResult<TimelinePage>,
  private val shown: TimelineUiState.Loaded? = null,
  private val savedState: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
  private val mutableUiState = MutableStateFlow<AssetDetailUiState>(AssetDetailUiState.Loading)
  val uiState: StateFlow<AssetDetailUiState> = mutableUiState.asStateFlow()
  private val toggledIds = mutableSetOf<String>()
  private val detailedIds = mutableSetOf<String>()
  private var detailsJob: Job? = null
  private var hasRemovedFavorite = false

  init {
    load()
  }

  fun load(): Job = viewModelScope.launch {
    val assetId = savedState[SETTLED_ID_KEY] ?: openedId
    val index = shown?.items?.indexOfFirst { it.id == assetId } ?: -1
    if (shown != null && index >= 0) {
      val assets = shown.items.map(repository::withFavoriteChange)
      mutableUiState.value = loaded(assets, index, shown.nextPage, shown.isFromCache)
    } else {
      mutableUiState.value = AssetDetailUiState.Loading
      locateAsset(assetId)
    }
  }

  // The cache only holds the first page, so its photos are shown until the live one replaces them.
  private fun loaded(assets: List<AssetDto>, index: Int, nextPage: Int?, isFromCache: Boolean) =
    AssetDetailUiState.Loaded(
      assets = assets,
      currentIndex = index,
      nextPage = if (isFromCache) FIRST_PAGE else nextPage,
      loadMoreFailed = isFromCache,
    )

  // Fetches the source's first page to rebuild the sibling list and find assetId's position in it.
  // An asset further down falls back to fetching just this one asset, disabling paging, rather than
  // re-querying further pages to keep searching.
  //
  // The search/metadata query that finds siblings never carries exifInfo (only GET /assets/{id}
  // does), so the opened asset is fetched too. Both requests start together: the pager shows as
  // soon as the list arrives and EXIF is merged in afterwards. The single fetch doubles as the
  // fallback, so it is never requested twice.
  private suspend fun locateAsset(assetId: String): Unit = coroutineScope {
    detailedIds += assetId
    val single = async { repository.asset(assetId) }
    val firstPage = fetchPage(null)
    val index =
      (firstPage as? ImmichResult.Success)?.value?.items?.indexOfFirst { it.id == assetId } ?: -1
    if (firstPage is ImmichResult.Success && index >= 0) {
      val page = firstPage.value
      mutableUiState.value = loaded(page.items, index, page.nextPage, firstPage.fromCache)
      // Best-effort: on failure the plain list entry stays.
      when (val result = single.await()) {
        is ImmichResult.Success -> mergeExif(result.value)
        is ImmichResult.Failure -> detailedIds -= assetId
      }
    } else {
      mutableUiState.value =
        when (val result = single.await()) {
          is ImmichResult.Success ->
            AssetDetailUiState.Loaded(assets = listOf(result.value), currentIndex = 0)
          is ImmichResult.Failure -> AssetDetailUiState.Error(result.error)
        }
    }
  }

  // Matches by id because the user may have paged, or loaded more siblings, while this was in
  // flight. Does nothing once the state has left Loaded, so a late result can't undo an error.
  private fun mergeExif(detailed: AssetDto) {
    updateLoaded { state ->
      state.copy(
        assets =
          state.assets.map { item ->
            when {
              item.id != detailed.id -> item
              detailed.id in toggledIds -> detailed.copy(isFavorite = item.isFavorite)
              else -> detailed
            }
          },
      )
    }
  }

  /**
   * Called whenever the sibling pager settles on a new page, so [AssetDetailUiState.Loaded.asset]
   * (what the favorite toggle and details panel act on) tracks what's actually on screen, to load
   * its place and camera data, and to load more once the user gets near the end of the list.
   */
  fun onPageSettled(index: Int): Job = viewModelScope.launch {
    val state = mutableUiState.value
    if (state is AssetDetailUiState.Loaded) {
      val asset = state.assets[index]
      savedState[SETTLED_ID_KEY] = asset.id
      updateLoaded { it.copy(currentIndex = index) }
      loadDetails(asset)
      if (index > state.assets.lastIndex - LOAD_MORE_DISTANCE) loadMore().join()
    }
  }

  /** After a failure, both the next settled page and the user can try again. */
  fun loadMore(): Job = viewModelScope.launch {
    val state = mutableUiState.value
    if (state is AssetDetailUiState.Loaded && state.nextPage != null && !state.isLoadingMore) {
      updateLoaded { it.copy(isLoadingMore = true, loadMoreFailed = false) }
      val result = fetchNext(state.nextPage)
      updateLoaded { it.withNextPage(result) }
    }
  }

  // Photos taken out of the favorites move the later ones up, some onto the page before the next.
  private suspend fun fetchNext(page: Int): ImmichResult<TimelinePage> {
    if (!hasRemovedFavorite || page == FIRST_PAGE) return fetchPage(page)
    hasRemovedFavorite = false
    val moved = fetchPage(page - 1)
    val next = if (moved is ImmichResult.Success) fetchPage(page) else moved
    hasRemovedFavorite = hasRemovedFavorite || next is ImmichResult.Failure
    return if (moved is ImmichResult.Success && next is ImmichResult.Success) {
      ImmichResult.Success(next.value.copy(items = moved.value.items + next.value.items))
    } else {
      next
    }
  }

  private fun AssetDetailUiState.Loaded.withNextPage(
    result: ImmichResult<TimelinePage>,
  ): AssetDetailUiState.Loaded {
    val fetched = result as? ImmichResult.Success
    val isLive = fetched?.fromCache == false
    // Photos from the cache only belong here if the list they are from has the current one too.
    val page = fetched?.value?.takeIf { isLive || it.items.any { item -> item.id == asset.id } }
    // The shown copies have details and favorites that the fetched ones lack.
    val shownById = assets.associateBy { it.id }
    val items = page?.items.orEmpty().map { shownById[it.id] ?: it }
    // The first page is only asked for when it wasn't loaded yet, so it also holds photos that come
    // before the shown ones.
    val merged = if (nextPage == FIRST_PAGE) items + assets else assets + items
    val distinct = merged.distinctBy { it.id }
    return copy(
      assets = distinct,
      currentIndex = distinct.indexOfFirst { it.id == asset.id },
      nextPage = if (isLive) page?.nextPage else nextPage,
      isLoadingMore = false,
      loadMoreFailed = !isLive,
    )
  }

  // Lists come without exifInfo. Leaving the photo cancels its request, so that swiping through a
  // lot of them doesn't queue them up.
  private fun loadDetails(asset: AssetDto) {
    if (asset.exifInfo != null || asset.id in detailedIds) return
    detailsJob?.cancel()
    detailsJob = viewModelScope.launch {
      val result = repository.asset(asset.id)
      if (result is ImmichResult.Success) {
        detailedIds += asset.id
        mergeExif(result.value)
      }
    }
  }

  /**
   * No-op if the asset hasn't loaded yet or a toggle is already in flight. On failure, silently
   * reverts to the previous value rather than surfacing a separate error UI - the same
   * deliberate-simplicity call as Timeline's failed load-more.
   */
  fun toggleFavorite(): Job = viewModelScope.launch {
    val state = mutableUiState.value
    if (state is AssetDetailUiState.Loaded && !state.isTogglingFavorite) {
      val asset = state.asset
      val newValue = !asset.isFavorite
      updateLoaded { it.copy(isTogglingFavorite = true) }
      // Swiping back right after the tap must not take it back.
      val result = withContext(NonCancellable) { repository.setFavorite(asset.id, newValue) }
      val succeeded = result is ImmichResult.Success
      if (succeeded) {
        toggledIds.add(asset.id)
        hasRemovedFavorite = hasRemovedFavorite || !newValue
      }
      updateLoaded { it.withFavorite(asset.id, newValue.takeIf { succeeded }) }
    }
  }

  private fun AssetDetailUiState.Loaded.withFavorite(id: String, value: Boolean?) =
    copy(
      assets = assets.map { if (it.id == id && value != null) it.copy(isFavorite = value) else it },
      isTogglingFavorite = false,
    )

  // Applies to whatever state is current rather than a snapshot taken before a suspension point,
  // so a concurrent EXIF merge or favorite toggle isn't overwritten by a stale copy.
  private fun updateLoaded(transform: (AssetDetailUiState.Loaded) -> AssetDetailUiState.Loaded) {
    mutableUiState.update { state ->
      if (state is AssetDetailUiState.Loaded) transform(state) else state
    }
  }
}
