package fi.nikosavola.immichwear.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import coil3.compose.rememberAsyncImagePainter
import fi.nikosavola.immichwear.data.api.AssetThumbnailSize
import fi.nikosavola.immichwear.data.api.thumbnailUrl

private const val TITLE_LINES = 3
private const val SCRIM_TOP_ALPHA = 0.2f
private const val SCRIM_BOTTOM_ALPHA = 0.8f

/**
 * A row with a photo behind its text. It is as tall without the photo as with it, so rows don't
 * move when the photo arrives. [pictureHeight] is how much of the photo shows above the text.
 */
@Composable
fun PhotoCard(
  assetId: String?,
  title: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  subtitle: String? = null,
  pictureHeight: Dp = 0.dp,
  transformation: SurfaceTransformation? = null,
) {
  val empty = ColorPainter(MaterialTheme.colorScheme.surfaceContainer)
  val scrim = remember {
    Brush.verticalGradient(
      listOf(Color.Black.copy(SCRIM_TOP_ALPHA), Color.Black.copy(SCRIM_BOTTOM_ALPHA)),
    )
  }
  Card(
    onClick = onClick,
    containerPainter =
      CardDefaults.containerPainter(
        image =
          rememberAsyncImagePainter(
            model = assetId?.let { thumbnailUrl(it, AssetThumbnailSize.THUMBNAIL) },
            placeholder = empty,
            error = empty,
            fallback = empty,
            contentScale = ContentScale.Crop,
          ),
        scrim = scrim,
        // Without it the photo is stretched to the card, whatever the scale says.
        sizeToIntrinsics = true,
        contentScale = ContentScale.Crop,
      ),
    modifier = modifier,
    transformation = transformation,
  ) {
    Spacer(Modifier.height(pictureHeight))
    Text(
      text = title,
      color = Color.White,
      style = MaterialTheme.typography.titleMedium,
      maxLines = TITLE_LINES,
      overflow = TextOverflow.Ellipsis,
    )
    if (subtitle != null) {
      Text(text = subtitle, color = Color.White, style = MaterialTheme.typography.bodyMedium)
    }
  }
}
