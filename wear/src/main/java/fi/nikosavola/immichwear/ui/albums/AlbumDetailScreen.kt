package fi.nikosavola.immichwear.ui.albums

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.ui.timeline.AssetGridScreen

@Composable
fun AlbumDetailScreen(
  viewModel: AlbumDetailViewModel,
  onAssetClick: (assetId: String) -> Unit,
  onNavigateToSettings: () -> Unit,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val albumName by viewModel.albumName.collectAsStateWithLifecycle()
  AssetGridScreen(
    title = albumName ?: stringResource(R.string.albums_title),
    uiState = uiState,
    emptyMessageRes = R.string.albums_detail_empty,
    onAssetClick = onAssetClick,
    onLoadMore = viewModel::loadMore,
    onRetry = viewModel::load,
    onGoToSettings = onNavigateToSettings,
  )
}
