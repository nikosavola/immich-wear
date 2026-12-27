package fi.nikosavola.immichwear.ui.timeline

import fi.nikosavola.immichwear.data.ImmichError
import fi.nikosavola.immichwear.data.api.dto.AssetDto

sealed interface TimelineUiState {
  data object Loading : TimelineUiState

  data class Error(val error: ImmichError) : TimelineUiState

  /**
   * [nextPage] is null once the last page has been loaded. [haveMovedUp] is true when photos left
   * the list since its last page was fetched, see [fetchNextPage].
   */
  data class Loaded(
    val items: List<AssetDto>,
    val nextPage: Int?,
    val isLoadingMore: Boolean = false,
    // True when [items] came from ImmichRepository's offline cache fallback rather than a live
    // fetch - see ImmichResult.Success.fromCache.
    val isFromCache: Boolean = false,
    val loadMoreFailed: Boolean = false,
    val haveMovedUp: Boolean = false,
  ) : TimelineUiState
}
