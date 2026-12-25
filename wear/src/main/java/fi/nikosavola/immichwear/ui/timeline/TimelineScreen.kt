package fi.nikosavola.immichwear.ui.timeline

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.nikosavola.immichwear.R

@Composable
fun TimelineScreen(
  viewModel: PagedAssetsViewModel,
  onAssetClick: (assetId: String) -> Unit,
  onNavigateToSettings: () -> Unit,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  AssetGridScreen(
    title = stringResource(R.string.timeline_title),
    uiState = uiState,
    emptyMessageRes = R.string.timeline_empty,
    onAssetClick = onAssetClick,
    onLoadMore = viewModel::loadMore,
    onRetry = viewModel::load,
    onGoToSettings = onNavigateToSettings,
  )
}
