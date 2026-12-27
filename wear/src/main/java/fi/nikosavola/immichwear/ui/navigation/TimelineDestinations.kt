package fi.nikosavola.immichwear.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.wear.compose.material3.DatePicker
import androidx.wear.compose.material3.DatePickerType
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.navigation.composable
import fi.nikosavola.immichwear.di.AppContainer
import fi.nikosavola.immichwear.ui.timeline.PagedAssetsViewModel
import fi.nikosavola.immichwear.ui.timeline.TimelineScreen
import java.time.LocalDate

private const val UNTIL_ARG = "until"
private const val SHOWN_ARG = "shown"

/** The list of all photos, and the question for the day that it should start at. */
internal fun NavGraphBuilder.timelineDestinations(
  appContainer: AppContainer,
  navController: NavHostController,
  shownPhotos: ShownPhotos,
) {
  composable(ImmichRoutes.TIMELINE_PATTERN, listOf(dayArgument(UNTIL_ARG))) { entry ->
    TimelineDestination(appContainer, navController, shownPhotos, entry.day(UNTIL_ARG))
  }
  composable(ImmichRoutes.PICK_DAY_PATTERN, listOf(dayArgument(SHOWN_ARG))) { entry ->
    PickDayDestination(navController, shown = entry.day(SHOWN_ARG))
  }
}

private fun dayArgument(name: String) =
  navArgument(name) {
    type = NavType.StringType
    nullable = true
  }

private fun NavBackStackEntry.day(argument: String): LocalDate? =
  arguments?.getString(argument)?.let(LocalDate::parse)

@Composable
private fun TimelineDestination(
  appContainer: AppContainer,
  navController: NavHostController,
  shownPhotos: ShownPhotos,
  until: LocalDate?,
) {
  val viewModel = viewModel {
    PagedAssetsViewModel({ page -> appContainer.repository.timeline(page, until) })
  }
  TimelineScreen(
    viewModel = viewModel,
    until = until,
    onPickDay = { navController.navigate(ImmichRoutes.pickDay(shown = until)) },
    onAssetClick = { assetId ->
      shownPhotos.list = viewModel.loaded
      navController.navigate(ImmichRoutes.assetDetailFromTimeline(assetId, until))
    },
    onNavigateToSettings = { navController.navigate(ImmichRoutes.SETTINGS) },
  )
}

@Composable
private fun PickDayDestination(navController: NavHostController, shown: LocalDate?) {
  val today = remember { LocalDate.now() }
  // The picker names its columns where the clock would be.
  ScreenScaffold(timeText = {}) {
    DatePicker(
      initialDate = shown ?: today,
      maxValidDate = today,
      // The year is what brings old photos near, whatever order the language has.
      datePickerType = DatePickerType.YearMonthDay,
      onDatePicked = { day ->
        navController.navigate(ImmichRoutes.timelineUntil(day)) {
          popUpTo(ImmichRoutes.PICK_DAY_PATTERN) { inclusive = true }
        }
      },
    )
  }
}
