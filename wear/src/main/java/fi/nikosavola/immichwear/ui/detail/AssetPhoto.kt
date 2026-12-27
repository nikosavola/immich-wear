package fi.nikosavola.immichwear.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Icon
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.data.api.dto.AssetTypeEnum
import fi.nikosavola.immichwear.ui.LoadingIndicator
import fi.nikosavola.immichwear.ui.timeline.RetryRow

private val VIDEO_SCRIM = Color.Black.copy(alpha = 0.55f)

// Above the caption, which covers the lower half.
private val OVERLAY_POSITION = BiasAlignment(0f, -0.4f)

@Stable
internal class PhotoLoading {
  var state by mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty)
  var attempts by mutableIntStateOf(0)

  val hasFailed: Boolean
    get() = state is AsyncImagePainter.State.Error

  /** Whether not even the thumbnail is there to look at. */
  val showsNothing: Boolean
    get() = state is AsyncImagePainter.State.Loading && state.painter == null
}

@Composable
internal fun BoxScope.AssetPhoto(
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
