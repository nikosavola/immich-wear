package fi.nikosavola.immichwear.ui.detail

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.rotary.RotaryScrollableBehavior
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.ui.ListScaffold

@Composable
internal fun PhotoDetailsScreen(
  asset: AssetDto,
  isTogglingFavorite: Boolean,
  onToggleFavorite: () -> Unit,
) {
  val listState = rememberTransformingLazyColumnState()
  ListScaffold(listState) { contentPadding ->
    PhotoDetailsList(
      asset = asset,
      isTogglingFavorite = isTogglingFavorite,
      onToggleFavorite = onToggleFavorite,
      contentPadding = contentPadding,
      state = listState,
      rotaryBehavior = RotaryScrollableDefaults.behavior(listState),
    )
  }
}

/**
 * When and where first, since that is what people look for, and the camera's data after it. Without
 * a [rotaryBehavior] the crown stays with what is behind the list.
 */
@Composable
internal fun PhotoDetailsList(
  asset: AssetDto,
  isTogglingFavorite: Boolean,
  onToggleFavorite: () -> Unit,
  contentPadding: PaddingValues,
  modifier: Modifier = Modifier,
  state: TransformingLazyColumnState = rememberTransformingLazyColumnState(),
  rotaryBehavior: RotaryScrollableBehavior? = null,
) {
  val context = LocalContext.current
  TransformingLazyColumn(
    state = state,
    contentPadding = contentPadding,
    modifier = modifier,
    rotaryScrollableBehavior = rotaryBehavior,
  ) {
    item {
      ListHeader {
        Text(
          text = formatTakenAt(context, asset.localDateTime),
          textAlign = TextAlign.Center,
          modifier = Modifier.padding(horizontal = 8.dp),
        )
      }
    }
    asset.exifInfo?.let(::formatLocation)?.let { place ->
      item { DetailText(place, MaterialTheme.typography.titleMedium) }
    }
    item {
      FilledTonalButton(
        onClick = onToggleFavorite,
        enabled = !isTogglingFavorite,
        icon = { FavoriteIcon(asset, contentDescription = null) },
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(text = favoriteLabel(asset))
      }
    }
    items(photoFacts(asset)) { fact ->
      DetailText(
        fact,
        MaterialTheme.typography.bodySmall,
        MaterialTheme.colorScheme.onSurfaceVariant,
        Modifier.minimumVerticalContentPadding(CardDefaults.minimumVerticalListContentPadding),
      )
    }
  }
}

@Composable
private fun DetailText(
  text: String,
  style: TextStyle,
  color: Color = MaterialTheme.colorScheme.onSurface,
  modifier: Modifier = Modifier,
) {
  Text(
    text = text,
    style = style,
    color = color,
    textAlign = TextAlign.Center,
    modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
  )
}
