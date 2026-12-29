package fi.nikosavola.immichwear.ui.home

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.ui.BigButton
import fi.nikosavola.immichwear.ui.BigButtonRow
import fi.nikosavola.immichwear.ui.ListScaffold
import fi.nikosavola.immichwear.ui.LoadingRow
import fi.nikosavola.immichwear.ui.PhotoCard
import fi.nikosavola.immichwear.ui.detail.formatTakenAt

private val HERO_PICTURE_HEIGHT = 24.dp

// Without a title, the first card has to start below the clock by itself.
private const val FIRST_CARD_TOP_FRACTION = 0.15f

/** Where the rows of Home lead. */
class HomeActions(
  val onLatestPhoto: () -> Unit,
  val onMemories: () -> Unit,
  val onAllPhotos: () -> Unit,
  val onSearch: () -> Unit,
  val onAlbums: () -> Unit,
  val onFavorites: () -> Unit,
  val onSettings: () -> Unit,
)

@Composable
fun HomeScreen(viewModel: HomeViewModel, actions: HomeActions) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  LifecycleResumeEffect(viewModel) {
    viewModel.onShown()
    onPauseOrDispose {}
  }
  // Signing in or out swaps the whole list, which starts at its top.
  key(uiState::class) { HomeList(uiState, actions) }
}

@Composable
private fun HomeList(uiState: HomeUiState, actions: HomeActions) {
  val listState = rememberTransformingLazyColumnState()
  val transformationSpec = rememberTransformationSpec()

  ListScaffold(listState) { contentPadding ->
    TransformingLazyColumn(state = listState, contentPadding = contentPadding) {
      when (uiState) {
        is HomeUiState.Loading -> {
          item { LoadingRow() }
        }
        is HomeUiState.NotConnected -> {
          item { ListHeader { Text(text = stringResource(R.string.app_name)) } }
          item { HomeMessage(text = stringResource(R.string.home_not_connected)) }
          item {
            Button(
              onClick = actions.onSettings,
              modifier =
                Modifier.fillMaxWidth()
                  .transformedHeight(this, transformationSpec)
                  .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
              transformation = SurfaceTransformation(transformationSpec),
            ) {
              Text(text = stringResource(R.string.settings_connect_button))
            }
          }
        }
        is HomeUiState.Connected -> {
          connectedHomeItems(transformationSpec, uiState, actions)
        }
      }
    }
  }
}

@Composable
private fun HomeMessage(text: String) {
  Text(
    text = text,
    textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
  )
}

private fun TransformingLazyColumnScope.connectedHomeItems(
  transformationSpec: TransformationSpec,
  state: HomeUiState.Connected,
  actions: HomeActions,
) {
  item(key = "latest") {
    PhotoCard(
      assetId = state.hero?.id,
      title = stringResource(R.string.home_latest_photo),
      // A blank line keeps the card's height while the photo loads.
      subtitle = state.hero?.let { formatTakenAt(LocalContext.current, it.localDateTime) } ?: "",
      onClick = if (state.hero != null) actions.onLatestPhoto else actions.onAllPhotos,
      pictureHeight = HERO_PICTURE_HEIGHT,
      modifier =
        Modifier.fillMaxWidth()
          .transformedHeight(this, transformationSpec)
          .minimumVerticalContentPadding(
            top = (LocalConfiguration.current.screenHeightDp * FIRST_CARD_TOP_FRACTION).dp,
            bottom = CardDefaults.minimumVerticalListContentPadding,
          ),
      transformation = SurfaceTransformation(transformationSpec),
    )
  }
  if (state.memories != null || state.expectsMemories) {
    item(key = "memories") {
      PhotoCard(
        assetId = state.memories?.assets?.first()?.id,
        title = stringResource(R.string.home_memory_title),
        subtitle =
          state.memories?.let {
            pluralStringResource(R.plurals.home_memory_years_ago, it.yearsAgo, it.yearsAgo)
          } ?: "",
        onClick = { if (state.memories != null) actions.onMemories() },
        modifier = Modifier.fillMaxWidth().transformedHeight(this, transformationSpec),
        transformation = SurfaceTransformation(transformationSpec),
      )
    }
  }
  browseItems(transformationSpec, actions)
}

private fun TransformingLazyColumnScope.browseItems(
  transformationSpec: TransformationSpec,
  actions: HomeActions,
) {
  item(key = "photos") {
    BigButtonRow(
      listOf(
        BigButton(
          R.drawable.ic_photos,
          label = R.string.home_photos,
          name = R.string.timeline_title,
          onClick = actions.onAllPhotos,
        ),
        BigButton(R.drawable.ic_favorite, R.string.favorites_title, onClick = actions.onFavorites),
      ),
      SurfaceTransformation(transformationSpec),
      Modifier.fillMaxWidth().transformedHeight(this, transformationSpec),
    )
  }
  item(key = "search") {
    BigButtonRow(
      listOf(
        BigButton(R.drawable.ic_search, R.string.search_title, onClick = actions.onSearch),
        BigButton(R.drawable.ic_albums, R.string.albums_title, onClick = actions.onAlbums),
      ),
      SurfaceTransformation(transformationSpec),
      Modifier.fillMaxWidth().transformedHeight(this, transformationSpec),
    )
  }
  item(key = "settings") {
    BigButtonRow(
      listOf(
        BigButton(R.drawable.ic_settings, R.string.settings_title, onClick = actions.onSettings),
      ),
      SurfaceTransformation(transformationSpec),
      Modifier.fillMaxWidth()
        .transformedHeight(this, transformationSpec)
        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
    )
  }
}
