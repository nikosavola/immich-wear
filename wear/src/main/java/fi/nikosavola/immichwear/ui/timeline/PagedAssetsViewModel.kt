package fi.nikosavola.immichwear.ui.timeline

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.nikosavola.immichwear.data.FavoriteUpdate
import fi.nikosavola.immichwear.data.ImmichResult
import fi.nikosavola.immichwear.data.TimelinePage
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Backs any [TimelineUiState]-driven grid, which only differ in the repository call that fetches
 * their pages. The grid of favorites also takes the [favoriteUpdates], to drop a photo that is no
 * favorite any more, and to show it again when it is added back.
 */
class PagedAssetsViewModel(
  private val fetch: suspend (page: Int?) -> ImmichResult<TimelinePage>,
  favoriteUpdates: Flow<FavoriteUpdate> = emptyFlow(),
) : ViewModel() {
  private val fetched = MutableStateFlow<TimelineUiState>(TimelineUiState.Loading)
  private val removedIds = MutableStateFlow(emptySet<String>())
  private val mutableIsRefreshing = MutableStateFlow(false)
  val isRefreshing: StateFlow<Boolean> = mutableIsRefreshing.asStateFlow()

  val uiState: StateFlow<TimelineUiState> =
    combine(fetched, removedIds) { state, removed ->
        if (state is TimelineUiState.Loaded && removed.isNotEmpty()) {
          state.copy(items = state.items.filterNot { it.id in removed }, haveMovedUp = true)
        } else {
          state
        }
      }
      .stateIn(viewModelScope, SharingStarted.Eagerly, TimelineUiState.Loading)

  init {
    load()
    viewModelScope.launch {
      favoriteUpdates.collect { (id, isFavorite) ->
        removedIds.update { if (isFavorite) it - id else it + id }
      }
    }
  }

  fun load(): Job = viewModelScope.launch {
    fetched.value = TimelineUiState.Loading
    removedIds.value = emptySet()
    fetched.value = loadPagedAssets(page = null, existing = emptyList(), fetch = fetch)
  }

  /** Fetches the list again from its start, while the photos that are there stay. */
  fun refresh(): Job = viewModelScope.launch {
    mutableIsRefreshing.value = true
    val latest = loadPagedAssets(page = null, existing = emptyList(), fetch = fetch)
    // The cache has less than what is on screen.
    val isLive = latest is TimelineUiState.Loaded && !latest.isFromCache
    fetched.update { shown ->
      if (!isLive && shown is TimelineUiState.Loaded) {
        shown.copy(isFromCache = true)
      } else {
        removedIds.value = emptySet()
        latest
      }
    }
    mutableIsRefreshing.value = false
  }

  /** No-op if already loading, or if the previous page was the last one. */
  fun loadMore(): Job = viewModelScope.launch {
    val state = fetched.value
    if (state is TimelineUiState.Loaded && state.nextPage != null && !state.isLoadingMore) {
      fetched.value = state.copy(isLoadingMore = true, loadMoreFailed = false)
      fetched.value =
        loadPagedAssets(page = state.nextPage, existing = state.items) {
          fetchNextPage(state.nextPage, haveMovedUp = removedIds.value.isNotEmpty(), fetch)
        }
    }
  }
}
