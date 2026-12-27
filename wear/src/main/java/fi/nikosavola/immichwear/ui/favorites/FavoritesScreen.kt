package fi.nikosavola.immichwear.ui.favorites

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.ui.timeline.AssetGridScreen
import fi.nikosavola.immichwear.ui.timeline.PagedAssetsViewModel

@Composable
fun FavoritesScreen(
  viewModel: PagedAssetsViewModel,
  onAssetClick: (assetId: String) -> Unit,
  onNavigateToSettings: () -> Unit,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
  AssetGridScreen(
    title = stringResource(R.string.favorites_title),
    uiState = uiState,
    emptyMessageRes = R.string.favorites_empty,
    onAssetClick = onAssetClick,
    onLoadMore = viewModel::loadMore,
    onRetry = viewModel::load,
    isRefreshing = isRefreshing,
    onRefresh = viewModel::refresh,
    onGoToSettings = onNavigateToSettings,
  )
}
