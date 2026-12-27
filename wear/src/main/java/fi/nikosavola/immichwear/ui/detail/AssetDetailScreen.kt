package fi.nikosavola.immichwear.ui.detail

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.pager.PagerState
import androidx.wear.compose.foundation.pager.VerticalPager
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwipeToDismissBox
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.data.api.dto.AssetTypeEnum
import fi.nikosavola.immichwear.ui.ErrorContent
import fi.nikosavola.immichwear.ui.LoadingIndicator
import fi.nikosavola.immichwear.ui.PhotoScaffold
import fi.nikosavola.immichwear.ui.timeline.RetryRow

private val VIDEO_SCRIM = Color.Black.copy(alpha = 0.55f)

// Above the caption, which covers the lower half.
private val OVERLAY_POSITION = BiasAlignment(0f, -0.4f)

@Composable
fun AssetDetailScreen(viewModel: AssetDetailViewModel, onNavigateToSettings: () -> Unit) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()

  when (val state = uiState) {
    is AssetDetailUiState.Loading -> {
      CenteredScreen { LoadingIndicator() }
    }
    is AssetDetailUiState.Error -> {
      CenteredScreen {
        ErrorContent(
          error = state.error,
          onRetry = viewModel::load,
          onGoToSettings = onNavigateToSettings,
        )
      }
    }
    is AssetDetailUiState.Loaded -> {
      AssetDetailContent(
        state = state,
        onToggleFavorite = viewModel::toggleFavorite,
        onPageSettled = viewModel::onPageSettled,
        onLoadMore = viewModel::loadMore,
      )
    }
  }
}

@Composable
private fun CenteredScreen(content: @Composable () -> Unit) {
  ScreenScaffold {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
  }
}

@Composable
private fun AssetDetailContent(
  state: AssetDetailUiState.Loaded,
  onToggleFavorite: () -> Unit,
  onPageSettled: (Int) -> Unit,
  onLoadMore: () -> Unit,
) {
  val pagerState = rememberPhotoPagerState(state, onPageSettled, onLoadMore)
  var previewLoadedId by remember { mutableStateOf<String?>(null) }

  // Keyed by the photo, since its page changes when newer photos are loaded before it.
  val motion = remember(state.asset.id) { PhotoMotion() }
  // Swiping left over the photo reveals this, live-tracking the drag (see ZoomableAssetPhoto);
  // swiping right within it (via SwipeToDismissBox) dismisses it - a nested, in-screen dismiss
  // distinct from the NavHost's own back-swipe.
  var showDetails by rememberSaveable(state.asset.id) { mutableStateOf(false) }
  val captionState = rememberPhotoCaptionState()

  // Holds off until the visible page's own preview is in, so the prefetch never competes with it
  // for the watch's slow link.
  PrefetchNextPreview(
    nextAsset = state.assets.getOrNull(state.currentIndex + 1),
    currentPreviewReady = previewLoadedId == state.asset.id,
  )

  if (showDetails) {
    DismissibleDetails(
      state = state,
      onToggleFavorite = onToggleFavorite,
      onDismissed = {
        showDetails = false
        motion.hideDetails()
      },
    )
  } else {
    PhotoScaffold(pagerState, isPinchEnabled = !motion.isZoomed) { contentPadding ->
      VerticalPager(
        state = pagerState,
        // Disabled while zoomed so a single-finger drag pans the photo (see photoGestures'
        // transformable canPan) instead of paging to the next/previous asset.
        userScrollEnabled = !motion.isZoomed,
        // The last key is new with every load, or the pager would follow it past the new photos.
        key = { state.assets.getOrNull(it)?.id ?: "more-$it" },
        modifier = Modifier.fillMaxSize(),
      ) { page ->
        val pageAsset = state.assets.getOrNull(page)
        Box(modifier = Modifier.fillMaxSize()) {
          if (pageAsset == null) {
            MorePhotos(
              hasFailed = state.loadMoreFailed,
              onRetry = onLoadMore,
              modifier = Modifier.align(Alignment.Center).padding(contentPadding),
            )
          } else if (page == pagerState.currentPage) {
            ZoomableAssetPhoto(
              asset = pageAsset,
              isTogglingFavorite = state.isTogglingFavorite,
              contentPadding = contentPadding,
              motion = motion,
              captionState = captionState,
              onToggleFavorite = onToggleFavorite,
              onShowDetails = { showDetails = true },
              onPreviewLoaded = { previewLoadedId = pageAsset.id },
            )
          } else {
            AssetPhoto(asset = pageAsset, modifier = Modifier.fillMaxSize())
          }
        }
      }
    }
  }
}

@Composable
private fun DismissibleDetails(
  state: AssetDetailUiState.Loaded,
  onToggleFavorite: () -> Unit,
  onDismissed: () -> Unit,
) {
  BackHandler(onBack = onDismissed)
  SwipeToDismissBox(onDismissed = onDismissed) { isBackground ->
    if (isBackground) {
      Box { AssetPhoto(asset = state.asset) }
    } else {
      PhotoDetailsScreen(
        asset = state.asset,
        isTogglingFavorite = state.isTogglingFavorite,
        onToggleFavorite = onToggleFavorite,
      )
    }
  }
}

// The pager owns the page on screen, and this reports it to the ViewModel.
@Composable
private fun rememberPhotoPagerState(
  state: AssetDetailUiState.Loaded,
  onPageSettled: (Int) -> Unit,
  onLoadMore: () -> Unit,
): PagerState {
  val currentState by rememberUpdatedState(state)
  // Not saved: after the process was recreated the photo can be on another page.
  val pagerState = remember {
    PagerState(currentPage = state.currentIndex) {
      currentState.assets.size + if (currentState.nextPage != null) 1 else 0
    }
  }
  var isPastPhotos by remember { mutableStateOf(false) }
  val settleOn = { page: Int ->
    isPastPhotos = page > currentState.assets.lastIndex
    if (isPastPhotos) onLoadMore() else onPageSettled(page)
  }

  LaunchedEffect(pagerState) { snapshotFlow { pagerState.settledPage }.collect { settleOn(it) } }

  LaunchedEffect(state.assets.size) {
    // The photos that were waited for go on from the last one seen. The page number can be the
    // same as before, so this reports it too.
    if (isPastPhotos) {
      pagerState.scrollToPage(state.currentIndex + 1)
      settleOn(pagerState.settledPage)
    }
  }
  return pagerState
}

@Composable
private fun MorePhotos(hasFailed: Boolean, onRetry: () -> Unit, modifier: Modifier = Modifier) {
  if (hasFailed) {
    RetryRow(
      text = stringResource(R.string.timeline_load_more_failed),
      onClick = onRetry,
      modifier = modifier,
    )
  } else {
    LoadingIndicator(modifier)
  }
}

@Composable
private fun PrefetchNextPreview(nextAsset: AssetDto?, currentPreviewReady: Boolean) {
  val context = LocalPlatformContext.current
  LaunchedEffect(nextAsset?.id, currentPreviewReady) {
    // Videos only show their poster frame behind an overlay, not worth the bytes.
    if (currentPreviewReady && nextAsset != null && nextAsset.type != AssetTypeEnum.VIDEO) {
      // execute, not enqueue, so the download is cancelled with the effect.
      SingletonImageLoader.get(context).execute(prefetchPreviewRequest(context, nextAsset.id))
    }
  }
}

// Renders the photo with its caption, and the details next to it while they are dragged in, all
// live-translated horizontally by motion.reveal so the swipe-left-to-reveal gesture tracks the
// finger instead of only animating after the gesture ends. Also handles pinch/double-tap zoom and
// pan while zoomed; paging to the next/previous photo is VerticalPager's job (see
// AssetDetailContent). The gestures sit on the box, so they also start on top of the caption.
@Composable
private fun ZoomableAssetPhoto(
  asset: AssetDto,
  isTogglingFavorite: Boolean,
  contentPadding: PaddingValues,
  motion: PhotoMotion,
  captionState: PhotoCaptionState,
  onToggleFavorite: () -> Unit,
  onShowDetails: () -> Unit,
  onPreviewLoaded: () -> Unit,
) {
  val isRevealing by remember(motion) { derivedStateOf { motion.reveal > 0f } }
  val isZoomed by remember(motion) { derivedStateOf { motion.isZoomed } }
  val loading = remember(asset.id) { PhotoLoading() }

  Box(
    modifier =
      Modifier.fillMaxSize()
        .clipToBounds()
        .photoGestures(motion, captionState, rememberCoroutineScope(), onShowDetails),
  ) {
    if (isRevealing) {
      PhotoDetailsList(
        asset = asset,
        isTogglingFavorite = isTogglingFavorite,
        onToggleFavorite = onToggleFavorite,
        contentPadding = contentPadding,
        modifier = Modifier.graphicsLayer { translationX = (1f - motion.reveal) * size.width },
      )
    }
    AssetPhoto(
      asset = asset,
      showsPlayBadge = !captionState.isVisible,
      isZoomed = isZoomed,
      loading = loading,
      onPreviewLoaded = onPreviewLoaded,
      modifier =
        Modifier.graphicsLayer {
            translationX = -motion.reveal * size.width + motion.offset.x
            translationY = motion.offset.y
            scaleX = motion.zoom
            scaleY = motion.zoom
          }
          .photoActions(asset, captionState, onToggleFavorite, onShowDetails),
    )
    PhotoCaption(
      asset = asset,
      isTogglingFavorite = isTogglingFavorite,
      isVisible = captionState.isVisible && !isZoomed,
      // Leaves room for the button to try again.
      showsPlace = !loading.hasFailed,
      onToggleFavorite = {
        captionState.show()
        onToggleFavorite()
      },
      onShowDetails = onShowDetails,
      modifier =
        Modifier.align(Alignment.BottomCenter).graphicsLayer {
          translationX = -motion.reveal * size.width
        },
    )
  }
}

// The gestures of the photo, for people who can't make them.
@Composable
private fun Modifier.photoActions(
  asset: AssetDto,
  captionState: PhotoCaptionState,
  onToggleFavorite: () -> Unit,
  onShowDetails: () -> Unit,
): Modifier {
  val showButtonsLabel = stringResource(R.string.photo_show_buttons)
  val actions =
    listOf(
      accessibilityAction(stringResource(R.string.photo_details), onShowDetails),
      accessibilityAction(favoriteLabel(asset), onToggleFavorite),
    )
  return semantics {
    onClick(showButtonsLabel) {
      captionState.show()
      true
    }
    customActions = actions
  }
}

private fun accessibilityAction(label: String, action: () -> Unit) =
  CustomAccessibilityAction(label) {
    action()
    true
  }

@Stable
private class PhotoLoading {
  var state by mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty)
  var attempts by mutableIntStateOf(0)

  val hasFailed: Boolean
    get() = state is AsyncImagePainter.State.Error

  /** Whether not even the thumbnail is there to look at. */
  val showsNothing: Boolean
    get() = state is AsyncImagePainter.State.Loading && state.painter == null
}

@Composable
private fun BoxScope.AssetPhoto(
  asset: AssetDto,
  modifier: Modifier = Modifier,
  // The caption says it in words, and reaches up here with large text.
  showsPlayBadge: Boolean = true,
  isZoomed: Boolean = false,
  loading: PhotoLoading = remember(asset.id) { PhotoLoading() },
  onPreviewLoaded: () -> Unit = {},
) {
  val context = LocalPlatformContext.current
  val request =
    remember(asset.id, isZoomed) {
      if (isZoomed) zoomedPreviewRequest(context, asset.id) else previewRequest(context, asset.id)
    }
  key(loading.attempts) {
    AsyncImage(
      model = request,
      onLoading = { loading.state = it },
      onSuccess = {
        loading.state = it
        onPreviewLoaded()
      },
      onError = { loading.state = it },
      contentDescription = photoName(LocalContext.current, asset),
      contentScale = ContentScale.Fit,
      modifier = modifier.fillMaxSize(),
    )
  }
  if (loading.hasFailed) {
    RetryRow(
      text = stringResource(R.string.photo_not_loaded),
      onClick = { loading.attempts++ },
      modifier = Modifier.align(OVERLAY_POSITION).padding(horizontal = 16.dp),
    )
  } else if (loading.showsNothing) {
    LoadingIndicator(Modifier.align(OVERLAY_POSITION))
  } else if (asset.type == AssetTypeEnum.VIDEO && showsPlayBadge) {
    Icon(
      painter = painterResource(R.drawable.ic_play_arrow),
      contentDescription = null,
      modifier =
        Modifier.align(OVERLAY_POSITION).background(VIDEO_SCRIM, CircleShape).padding(8.dp),
    )
  }
}
