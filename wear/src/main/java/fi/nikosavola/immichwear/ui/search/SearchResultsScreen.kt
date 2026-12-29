package fi.nikosavola.immichwear.ui.search

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.ui.timeline.AssetGridScreen
import fi.nikosavola.immichwear.ui.timeline.GridAction
import fi.nikosavola.immichwear.ui.timeline.PagedAssetsViewModel

// Shows whether the watch heard it right.
private const val DESCRIPTION_LINES = 6

/** The photos that look like the [description], under the words as they were understood. */
@Composable
fun SearchResultsScreen(
  description: String,
  viewModel: PagedAssetsViewModel,
  onSearchAgain: () -> Unit,
  onAssetClick: (assetId: String) -> Unit,
  onNavigateToSettings: () -> Unit,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
  AssetGridScreen(
    title = description,
    uiState = uiState,
    emptyMessageRes = R.string.search_empty,
    onAssetClick = onAssetClick,
    onLoadMore = viewModel::loadMore,
    onRetry = viewModel::load,
    isRefreshing = isRefreshing,
    onRefresh = viewModel::refresh,
    onGoToSettings = onNavigateToSettings,
    action = GridAction(R.drawable.ic_search, R.string.search_again, onClick = onSearchAgain),
    isByTime = false,
    titleLines = DESCRIPTION_LINES,
  )
}
