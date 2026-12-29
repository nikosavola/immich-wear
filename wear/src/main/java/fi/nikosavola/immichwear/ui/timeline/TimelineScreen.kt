package fi.nikosavola.immichwear.ui.timeline

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.ui.detail.formatDay
import java.time.LocalDate

/** All photos, or with [until] those taken on that day or before it. */
@Composable
fun TimelineScreen(
  viewModel: PagedAssetsViewModel,
  until: LocalDate?,
  onPickDay: () -> Unit,
  onAssetClick: (assetId: String) -> Unit,
  onNavigateToSettings: () -> Unit,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
  AssetGridScreen(
    title =
      until?.let { formatDay(LocalContext.current, it) } ?: stringResource(R.string.timeline_title),
    uiState = uiState,
    emptyMessageRes = if (until == null) R.string.timeline_empty else R.string.timeline_empty_until,
    onAssetClick = onAssetClick,
    onLoadMore = viewModel::loadMore,
    onRetry = viewModel::load,
    isRefreshing = isRefreshing,
    onRefresh = viewModel::refresh,
    onGoToSettings = onNavigateToSettings,
    action = GridAction(R.drawable.ic_calendar, R.string.timeline_go_to_date, onClick = onPickDay),
  )
}
