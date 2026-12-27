package fi.nikosavola.immichwear.ui.albums

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.PullToRefreshBox
import androidx.wear.compose.material3.PullToRefreshState
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.data.api.dto.AlbumDto
import fi.nikosavola.immichwear.ui.ErrorContent
import fi.nikosavola.immichwear.ui.ListScaffold
import fi.nikosavola.immichwear.ui.LoadingRow
import fi.nikosavola.immichwear.ui.PhotoCard

private val ALBUM_PICTURE_HEIGHT = 16.dp

@Composable
fun AlbumsScreen(
  viewModel: AlbumsViewModel,
  onAlbumClick: (AlbumDto) -> Unit,
  onNavigateToSettings: () -> Unit,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
  val listState = rememberTransformingLazyColumnState()
  val transformationSpec = rememberTransformationSpec()

  ListScaffold(listState) { contentPadding ->
    PullToRefreshBox(
      isRefreshing = isRefreshing,
      state = remember { PullToRefreshState() },
      onRefresh = { viewModel.refresh() },
      enabled = uiState is AlbumsUiState.Loaded,
    ) {
      TransformingLazyColumn(state = listState, contentPadding = contentPadding) {
        item { ListHeader { Text(text = stringResource(R.string.albums_title)) } }
        when (val state = uiState) {
          is AlbumsUiState.Loading -> {
            item { LoadingRow() }
          }
          is AlbumsUiState.Error -> {
            item {
              ErrorContent(
                error = state.error,
                onRetry = viewModel::load,
                onGoToSettings = onNavigateToSettings,
              )
            }
          }
          is AlbumsUiState.Loaded -> {
            if (state.albums.isEmpty()) {
              item { AlbumsMessage(text = stringResource(R.string.albums_empty)) }
            } else {
              items(items = state.albums, key = AlbumDto::id) { album ->
                AlbumRow(
                  album = album,
                  onClick = { onAlbumClick(album) },
                  modifier =
                    Modifier.fillMaxWidth()
                      .transformedHeight(this, transformationSpec)
                      .minimumVerticalContentPadding(
                        CardDefaults.minimumVerticalListContentPadding,
                      ),
                  transformation = SurfaceTransformation(transformationSpec),
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun AlbumsMessage(text: String) {
  Text(
    text = text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
  )
}

@Composable
private fun AlbumRow(
  album: AlbumDto,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  transformation: SurfaceTransformation? = null,
) {
  PhotoCard(
    assetId = album.albumThumbnailAssetId,
    title = album.albumName,
    subtitle =
      pluralStringResource(R.plurals.albums_asset_count, album.assetCount, album.assetCount),
    onClick = onClick,
    pictureHeight = ALBUM_PICTURE_HEIGHT,
    modifier = modifier,
    transformation = transformation,
  )
}
