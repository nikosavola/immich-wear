package fi.nikosavola.immichwear.ui.timeline

import fi.nikosavola.immichwear.data.ImmichResult
import fi.nikosavola.immichwear.data.TimelinePage
import fi.nikosavola.immichwear.data.api.dto.AssetDto

internal const val FIRST_PAGE = 1

/**
 * Fetches [page], and the one before it too when photos [haveMovedUp]: pages are counted from the
 * start of the list, so photos that leave it move later ones onto a page that was fetched already.
 */
internal suspend fun fetchNextPage(
  page: Int,
  haveMovedUp: Boolean,
  fetch: suspend (Int?) -> ImmichResult<TimelinePage>,
): ImmichResult<TimelinePage> {
  if (!haveMovedUp || page == FIRST_PAGE) return fetch(page)
  val moved = fetch(page - 1)
  val next = if (moved is ImmichResult.Success) fetch(page) else moved
  return if (moved is ImmichResult.Success && next is ImmichResult.Success) {
    ImmichResult.Success(next.value.copy(items = moved.value.items + next.value.items))
  } else {
    next
  }
}

/**
 * Shared paging step for any [TimelineUiState]-driven grid (the all-photos Timeline and per-album
 * grids): appends a fetched page to [existing], or on failure either surfaces an error (first page)
 * or keeps what is there and offers to try again (a later page).
 */
internal suspend fun loadPagedAssets(
  page: Int?,
  existing: List<AssetDto>,
  fetch: suspend (Int?) -> ImmichResult<TimelinePage>,
): TimelineUiState =
  when (val result = fetch(page)) {
    is ImmichResult.Success -> {
      // Pagination is by page number over a live, newest-first list: a page fetched after new
      // assets landed on the server can overlap the previous page. Deduping by id keeps that from
      // producing duplicate LazyColumn keys (a hard crash) or a visibly repeated row.
      val items = (existing + result.value.items).distinctBy { it.id }
      TimelineUiState.Loaded(
        items = items,
        nextPage = result.value.nextPage,
        isFromCache = result.fromCache,
      )
    }
    is ImmichResult.Failure -> {
      if (existing.isEmpty()) {
        TimelineUiState.Error(result.error)
      } else {
        TimelineUiState.Loaded(items = existing, nextPage = page, loadMoreFailed = true)
      }
    }
  }
