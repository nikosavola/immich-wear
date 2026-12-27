package fi.nikosavola.immichwear.ui.timeline

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import coil3.compose.AsyncImage
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.data.api.AssetThumbnailSize
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.data.api.dto.AssetTypeEnum
import fi.nikosavola.immichwear.data.api.thumbnailUrl
import fi.nikosavola.immichwear.ui.detail.photoName

private val THUMBNAIL_CORNER_RADIUS = 8.dp
private val VIDEO_BADGE_PADDING = 4.dp
private val VIDEO_BADGE_SIZE = 18.dp

/**
 * One square grid cell: the asset's thumbnail, cropped to fill, with a small play badge for videos.
 */
@Composable
fun AssetThumbnail(asset: AssetDto, onClick: () -> Unit, modifier: Modifier = Modifier) {
  Box(
    modifier =
      modifier
        .aspectRatio(1f)
        .clip(RoundedCornerShape(THUMBNAIL_CORNER_RADIUS))
        .background(MaterialTheme.colorScheme.surfaceContainer)
        .clickable(onClick = onClick),
  ) {
    AsyncImage(
      model = thumbnailUrl(asset.id, AssetThumbnailSize.THUMBNAIL),
      contentDescription = photoName(LocalContext.current, asset),
      contentScale = ContentScale.Crop,
      modifier = Modifier.fillMaxSize(),
    )
    if (asset.type == AssetTypeEnum.VIDEO) {
      VideoBadge(Modifier.align(Alignment.BottomEnd).padding(VIDEO_BADGE_PADDING))
    }
  }
}

@Composable
private fun VideoBadge(modifier: Modifier = Modifier) {
  Box(modifier = modifier.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp))) {
    Icon(
      painter = painterResource(R.drawable.ic_play_arrow),
      contentDescription = null,
      tint = Color.White,
      modifier = Modifier.size(VIDEO_BADGE_SIZE),
    )
  }
}
