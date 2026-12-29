package fi.nikosavola.immichwear.ui.timeline

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.CompactButtonDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.PullToRefreshBox
import androidx.wear.compose.material3.PullToRefreshState
import androidx.wear.compose.material3.Text
import fi.nikosavola.immichwear.ui.ListScaffold
import fi.nikosavola.immichwear.ui.detail.formatTakenOn
import kotlinx.coroutines.delay

private const val TITLE_LINES = 3

// A name that just fits in one line would otherwise reach the round edge.
private val TITLE_SIDE_PADDING = 8.dp
private const val LOAD_MORE_ROWS = 4
private const val DATE_LINGER_MILLIS = 800L
private const val DATE_BACKGROUND_ALPHA = 0.7f
private val DATE_TOP = 8.dp

/** What a grid offers to do besides opening a photo. */
class GridAction(
  @param:DrawableRes val icon: Int,
  @param:StringRes val label: Int,
  val onClick: () -> Unit,
)

/**
 * A titled grid of photos that loads more while it scrolls. A list in the order of time tells how
 * far back it is. The [action] is offered above the photos.
 */
@Composable
fun AssetGridScreen(
  title: String,
  uiState: TimelineUiState,
  @StringRes emptyMessageRes: Int,
  onAssetClick: (assetId: String) -> Unit,
  onLoadMore: () -> Unit,
  onRetry: () -> Unit,
  onGoToSettings: () -> Unit,
  isRefreshing: Boolean,
  onRefresh: () -> Unit,
  action: GridAction? = null,
  isByTime: Boolean = true,
  titleLines: Int = TITLE_LINES,
) {
  // A list keeps its place when rows arrive, which would leave a tall title under the clock.
  val listState = key(uiState is TimelineUiState.Loaded) { rememberTransformingLazyColumnState() }
  LoadMoreNearEnd(listState, uiState, onLoadMore)
  val shownAction = action.takeIf { uiState !is TimelineUiState.Error }

  ListScaffold(listState) { contentPadding ->
    PullToRefreshBox(
      isRefreshing = isRefreshing,
      state = remember { PullToRefreshState() },
      onRefresh = onRefresh,
      enabled = uiState is TimelineUiState.Loaded,
    ) {
      TransformingLazyColumn(state = listState, contentPadding = contentPadding) {
        item {
          ListHeader {
            Text(
              text = title,
              maxLines = titleLines,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.padding(horizontal = TITLE_SIDE_PADDING),
            )
          }
        }
        if (shownAction != null) item { ActionButton(shownAction) }
        assetGridItems(
          uiState = uiState,
          emptyMessageRes = emptyMessageRes,
          onAssetClick = onAssetClick,
          onLoadMore = onLoadMore,
          onRetry = onRetry,
          onGoToSettings = onGoToSettings,
        )
      }
    }
    if (isByTime && uiState is TimelineUiState.Loaded) {
      val rowsAbove = listOf(true, shownAction != null, uiState.isFromCache).count { it }
      DateWhileScrolling(listState, uiState, rowsAbove)
    }
  }
}

@Composable
private fun ActionButton(action: GridAction) {
  Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    CompactButton(
      onClick = action.onClick,
      colors = ButtonDefaults.filledTonalButtonColors(),
      icon = {
        Icon(
          painterResource(action.icon),
          contentDescription = null,
          modifier = Modifier.size(CompactButtonDefaults.ExtraSmallIconSize),
        )
      },
    ) {
      Text(stringResource(action.label))
    }
  }
}

@Composable
private fun LoadMoreNearEnd(
  listState: TransformingLazyColumnState,
  uiState: TimelineUiState,
  onLoadMore: () -> Unit,
) {
  val loadMore by rememberUpdatedState(onLoadMore)
  val canLoadMore =
    uiState is TimelineUiState.Loaded &&
      uiState.nextPage != null &&
      !uiState.isLoadingMore &&
      !uiState.loadMoreFailed
  if (canLoadMore) {
    LaunchedEffect(listState) {
      snapshotFlow {
        val layout = listState.layoutInfo
        val lastVisible = layout.visibleItems.lastOrNull()?.index ?: 0
        lastVisible >= layout.totalItemsCount - LOAD_MORE_ROWS
      }
        .collect { isNearEnd -> if (isNearEnd) loadMore() }
    }
  }
}

// The date of the photos in the middle of the screen, in place of the clock while scrolling.
@Composable
private fun BoxScope.DateWhileScrolling(
  listState: TransformingLazyColumnState,
  uiState: TimelineUiState.Loaded,
  rowsAbove: Int,
) {
  var isShown by remember { mutableStateOf(false) }
  LaunchedEffect(listState.isScrollInProgress) {
    if (listState.isScrollInProgress) {
      isShown = true
    } else {
      delay(DATE_LINGER_MILLIS)
      isShown = false
    }
  }
  val middle by
    remember(listState, uiState.items, rowsAbove) {
      derivedStateOf {
        uiState.items.getOrNull((listState.anchorItemIndex - rowsAbove) * GRID_COLUMNS)
      }
    }
  val isTitleGone by
    remember(listState, rowsAbove) {
      derivedStateOf {
        listState.layoutInfo.visibleItems.firstOrNull().let { it != null && it.index >= rowsAbove }
      }
    }
  AnimatedVisibility(
    visible = isShown && isTitleGone && middle != null,
    enter = fadeIn(),
    exit = fadeOut(),
    modifier = Modifier.align(Alignment.TopCenter).padding(top = DATE_TOP),
  ) {
    Text(
      text = middle?.let { formatTakenOn(LocalContext.current, it.localDateTime) }.orEmpty(),
      style = MaterialTheme.typography.labelMedium,
      color = Color.White,
      modifier =
        Modifier.background(Color.Black.copy(DATE_BACKGROUND_ALPHA), CircleShape)
          .padding(horizontal = 10.dp, vertical = 4.dp)
          .clearAndSetSemantics {},
    )
  }
}
