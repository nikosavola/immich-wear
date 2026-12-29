package fi.nikosavola.immichwear.ui.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.wear.compose.navigation.composable
import fi.nikosavola.immichwear.di.AppContainer
import fi.nikosavola.immichwear.ui.search.SearchResultsScreen
import fi.nikosavola.immichwear.ui.search.rememberSearchInput
import fi.nikosavola.immichwear.ui.timeline.PagedAssetsViewModel

private const val DESCRIPTION_ARG = "description"

internal fun NavGraphBuilder.searchDestination(
  appContainer: AppContainer,
  navController: NavHostController,
  shownPhotos: ShownPhotos,
) {
  composable(
    SearchRoutes.PATTERN,
    listOf(navArgument(DESCRIPTION_ARG) { type = NavType.StringType }),
  ) { entry ->
    val description = entry.arguments?.getString(DESCRIPTION_ARG).orEmpty()
    SearchDestination(appContainer, navController, shownPhotos, description)
  }
}

@Composable
private fun SearchDestination(
  appContainer: AppContainer,
  navController: NavHostController,
  shownPhotos: ShownPhotos,
  description: String,
) {
  val viewModel = viewModel {
    PagedAssetsViewModel({ page -> appContainer.repository.photosLike(description, page) })
  }
  val searchAgain = rememberSearchInput { next ->
    navController.navigate(SearchRoutes.results(next)) {
      popUpTo(SearchRoutes.PATTERN) { inclusive = true }
    }
  }
  SearchResultsScreen(
    description = description,
    viewModel = viewModel,
    onSearchAgain = searchAgain,
    onAssetClick = { assetId ->
      shownPhotos.list = viewModel.loaded
      navController.navigate(SearchRoutes.assetDetail(description, assetId))
    },
    onNavigateToSettings = { navController.navigate(ImmichRoutes.SETTINGS) },
  )
}
