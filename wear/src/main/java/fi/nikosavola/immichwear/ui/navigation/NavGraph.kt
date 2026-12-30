package fi.nikosavola.immichwear.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import fi.nikosavola.immichwear.data.ImmichRepository
import fi.nikosavola.immichwear.data.ImmichResult
import fi.nikosavola.immichwear.data.TimelinePage
import fi.nikosavola.immichwear.datalayer.phoneAppOpener
import fi.nikosavola.immichwear.di.AppContainer
import fi.nikosavola.immichwear.ui.PinchHost
import fi.nikosavola.immichwear.ui.albums.AlbumDetailScreen
import fi.nikosavola.immichwear.ui.albums.AlbumsScreen
import fi.nikosavola.immichwear.ui.albums.AlbumsViewModel
import fi.nikosavola.immichwear.ui.detail.AssetDetailScreen
import fi.nikosavola.immichwear.ui.detail.AssetDetailViewModel
import fi.nikosavola.immichwear.ui.favorites.FavoritesScreen
import fi.nikosavola.immichwear.ui.home.HomeActions
import fi.nikosavola.immichwear.ui.home.HomeScreen
import fi.nikosavola.immichwear.ui.home.HomeUiState
import fi.nikosavola.immichwear.ui.home.HomeViewModel
import fi.nikosavola.immichwear.ui.search.rememberSearchInput
import fi.nikosavola.immichwear.ui.settings.SettingsScreen
import fi.nikosavola.immichwear.ui.settings.SettingsViewModel
import fi.nikosavola.immichwear.ui.timeline.PagedAssetsViewModel
import fi.nikosavola.immichwear.ui.timeline.TimelineUiState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map

private const val SOURCE_ARG = "source"
private const val ASSET_ID_ARG = "assetId"
private const val ALBUM_ID_ARG = "albumId"
private const val ALBUM_NAME_ARG = "albumName"

@Composable
fun ImmichNavHost(
  appContainer: AppContainer,
  navController: NavHostController = rememberSwipeDismissableNavController(),
  startDestination: String = ImmichRoutes.HOME,
  requestedRoute: String? = null,
  onRequestDone: () -> Unit = {},
) {
  // What the viewer pages through. Not saved: after the process was recreated it fetches the list.
  val shownPhotos = remember { ShownPhotos() }
  // Runs after the first composition, which gives the controller its graph.
  LaunchedEffect(requestedRoute) {
    if (requestedRoute != null) {
      // The photo can also be in the list that was open, which is another one than the tile's.
      shownPhotos.list = null
      navController.navigate(requestedRoute) {
        popUpTo(ImmichRoutes.HOME)
        launchSingleTop = true
      }
      onRequestDone()
    }
  }
  LeaveListsOfLastAccount(appContainer, navController, shownPhotos)
  PinchHost {
    AppScaffold {
      SwipeDismissableNavHost(navController = navController, startDestination = startDestination) {
        composable(ImmichRoutes.HOME) { HomeDestination(appContainer, navController, shownPhotos) }
        composable(ImmichRoutes.SETTINGS) { SettingsDestination(appContainer, navController) }
        timelineDestinations(appContainer, navController, shownPhotos)
        searchDestination(appContainer, navController, shownPhotos)
        composable(ImmichRoutes.FAVORITES) {
          FavoritesDestination(appContainer, navController, shownPhotos)
        }
        composable(
          ImmichRoutes.ASSET_DETAIL_PATTERN,
          arguments =
            listOf(
              navArgument(SOURCE_ARG) { type = NavType.StringType },
              navArgument(ASSET_ID_ARG) { type = NavType.StringType },
            ),
        ) { backStackEntry ->
          val source = backStackEntry.arguments?.getString(SOURCE_ARG).orEmpty()
          val assetId = backStackEntry.arguments?.getString(ASSET_ID_ARG).orEmpty()
          AssetDetailDestination(appContainer, navController, shownPhotos, source, assetId)
        }
        composable(ImmichRoutes.ALBUMS) { AlbumsDestination(appContainer, navController) }
        composable(
          ImmichRoutes.ALBUM_DETAIL_PATTERN,
          arguments =
            listOf(
              navArgument(ALBUM_ID_ARG) { type = NavType.StringType },
              navArgument(ALBUM_NAME_ARG) { defaultValue = "" },
            ),
        ) { backStackEntry ->
          val albumId = backStackEntry.arguments?.getString(ALBUM_ID_ARG).orEmpty()
          val name = backStackEntry.arguments?.getString(ALBUM_NAME_ARG).orEmpty()
          AlbumDetailDestination(appContainer, navController, shownPhotos, albumId, name)
        }
      }
    }
  }
}

// The phone can sign in to another account at any time. The settings follow that by themselves.
@Composable
private fun LeaveListsOfLastAccount(
  appContainer: AppContainer,
  navController: NavHostController,
  shownPhotos: ShownPhotos,
) {
  LaunchedEffect(navController) {
    appContainer.settingsStore.settings
      .map { it.serverUrl to it.apiKey }
      .distinctUntilChanged()
      .drop(1)
      .collect {
        shownPhotos.list = null
        val below = navController.previousBackStackEntry?.destination?.route
        if (navController.currentDestination?.route != ImmichRoutes.SETTINGS) {
          navController.popBackStack(ImmichRoutes.HOME, inclusive = false)
        } else if (below != null && below != ImmichRoutes.HOME) {
          navController.navigate(ImmichRoutes.SETTINGS) { popUpTo(ImmichRoutes.HOME) }
        }
      }
  }
}

internal class ShownPhotos {
  var list: TimelineUiState.Loaded? = null
}

private val HomeViewModel.connected: HomeUiState.Connected?
  get() = uiState.value as? HomeUiState.Connected

internal val PagedAssetsViewModel.loaded: TimelineUiState.Loaded?
  get() = uiState.value as? TimelineUiState.Loaded

@Composable
private fun HomeDestination(
  appContainer: AppContainer,
  navController: NavHostController,
  shownPhotos: ShownPhotos,
) {
  val viewModel = viewModel {
    HomeViewModel(appContainer.settingsStore, appContainer.repository)
  }
  val search = rememberSearchInput { navController.navigate(SearchRoutes.results(it)) }
  val actions =
    remember(viewModel, navController, search) {
      HomeActions(
        onLatestPhoto = {
          viewModel.connected?.hero?.let { hero ->
            // Opens on the photo already shown, and the first page of the library follows it.
            shownPhotos.list = TimelineUiState.Loaded(items = listOf(hero), nextPage = 1)
            navController.navigate(ImmichRoutes.assetDetailFromTimeline(hero.id))
          }
        },
        onMemories = {
          viewModel.connected?.memories?.assets?.let { assets ->
            shownPhotos.list = TimelineUiState.Loaded(items = assets, nextPage = null)
            navController.navigate(ImmichRoutes.assetDetailFromMemory(assets.first().id))
          }
        },
        onAllPhotos = { navController.navigate(ImmichRoutes.TIMELINE) },
        onSearch = search,
        onAlbums = { navController.navigate(ImmichRoutes.ALBUMS) },
        onFavorites = { navController.navigate(ImmichRoutes.FAVORITES) },
        onSettings = { navController.navigate(ImmichRoutes.SETTINGS) },
      )
    }
  HomeScreen(viewModel = viewModel, actions = actions)
}

@Composable
private fun SettingsDestination(appContainer: AppContainer, navController: NavHostController) {
  val viewModel = viewModel {
    SettingsViewModel(
      repository = appContainer.repository,
      settingsStore = appContainer.settingsStore,
    )
  }
  val context = LocalContext.current.applicationContext
  SettingsScreen(
    viewModel = viewModel,
    openPhoneApp = remember(context) { phoneAppOpener(context) },
    onSignedIn = {
      // Home isn't there when the tile opened the settings.
      if (!navController.popBackStack(ImmichRoutes.HOME, inclusive = false)) {
        navController.navigate(ImmichRoutes.HOME) {
          popUpTo(ImmichRoutes.SETTINGS) { inclusive = true }
        }
      }
    },
  )
}

@Composable
private fun FavoritesDestination(
  appContainer: AppContainer,
  navController: NavHostController,
  shownPhotos: ShownPhotos,
) {
  val viewModel = viewModel {
    val repository = appContainer.repository
    PagedAssetsViewModel(repository::favorites, repository.favoriteUpdates)
  }
  FavoritesScreen(
    viewModel = viewModel,
    onAssetClick = { assetId ->
      shownPhotos.list = viewModel.loaded
      navController.navigate(ImmichRoutes.assetDetailFromFavorites(assetId))
    },
    onNavigateToSettings = { navController.navigate(ImmichRoutes.SETTINGS) },
  )
}

@Composable
private fun AssetDetailDestination(
  appContainer: AppContainer,
  navController: NavHostController,
  shownPhotos: ShownPhotos,
  source: String,
  assetId: String,
) {
  val viewModel = viewModel {
    AssetDetailViewModel(
      repository = appContainer.repository,
      openedId = assetId,
      fetchPage = fetchPageFor(source, appContainer.repository),
      shown = shownPhotos.list,
      savedState = createSavedStateHandle(),
    )
  }
  AssetDetailScreen(
    viewModel = viewModel,
    onNavigateToSettings = { navController.navigate(ImmichRoutes.SETTINGS) },
  )
}

// Maps the `source` nav argument (see ImmichRoutes.assetDetailFromTimeline and friends) back to
// the repository call that produces the same paginated list, so AssetDetailViewModel can
// re-locate the tapped asset within it and page to its siblings.
private fun fetchPageFor(
  source: String,
  repository: ImmichRepository,
): suspend (Int?) -> ImmichResult<TimelinePage> {
  val albumId = ImmichRoutes.albumIdFromSource(source)
  val description = SearchRoutes.descriptionFromSource(source)
  return when {
    source == ImmichRoutes.SOURCE_FAVORITES -> repository::favorites
    source == ImmichRoutes.SOURCE_MEMORY -> { _ ->
      memoriesAsPage(repository)
    }
    albumId != null -> { page ->
      repository.albumAssets(albumId, page)
    }
    description != null -> { page ->
      repository.photosLike(description, page)
    }
    else -> { page ->
      repository.timeline(page, ImmichRoutes.untilFromSource(source))
    }
  }
}

// Memories aren't paginated - the server returns the whole day's set in one response - so this
// flattens every matching year's assets into a single non-paginated TimelinePage for sibling
// paging, same shape AssetDetailViewModel expects from every other source.
private suspend fun memoriesAsPage(repository: ImmichRepository): ImmichResult<TimelinePage> =
  when (val result = repository.memories()) {
    is ImmichResult.Success ->
      ImmichResult.Success(
        TimelinePage(items = result.value.flatMap { it.assets }, nextPage = null),
      )
    is ImmichResult.Failure -> result
  }

@Composable
private fun AlbumsDestination(appContainer: AppContainer, navController: NavHostController) {
  val viewModel = viewModel { AlbumsViewModel(appContainer.repository) }
  AlbumsScreen(
    viewModel = viewModel,
    onAlbumClick = { navController.navigate(ImmichRoutes.albumDetail(it.id, it.albumName)) },
    onNavigateToSettings = { navController.navigate(ImmichRoutes.SETTINGS) },
  )
}

@Composable
private fun AlbumDetailDestination(
  appContainer: AppContainer,
  navController: NavHostController,
  shownPhotos: ShownPhotos,
  albumId: String,
  albumName: String,
) {
  val viewModel = viewModel {
    PagedAssetsViewModel({ page -> appContainer.repository.albumAssets(albumId, page) })
  }
  AlbumDetailScreen(
    albumName = albumName,
    viewModel = viewModel,
    onAssetClick = { assetId ->
      shownPhotos.list = viewModel.loaded
      navController.navigate(ImmichRoutes.assetDetailFromAlbum(albumId, assetId))
    },
    onNavigateToSettings = { navController.navigate(ImmichRoutes.SETTINGS) },
  )
}
