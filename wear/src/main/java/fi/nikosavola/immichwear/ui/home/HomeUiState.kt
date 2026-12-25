package fi.nikosavola.immichwear.ui.home

import fi.nikosavola.immichwear.data.api.dto.AssetDto

sealed interface HomeUiState {
  data object Loading : HomeUiState

  data object NotConnected : HomeUiState

  /**
   * [hero] is the newest photo, null while loading or for an empty library. [memories] is null
   * while loading and on days without any. [expectsMemories] keeps the place of the memories card
   * while they load, so the rows below it don't move under a finger.
   */
  data class Connected(
    val hero: AssetDto? = null,
    val memories: HomeMemories? = null,
    val expectsMemories: Boolean = false,
  ) : HomeUiState
}

/** The photos of this day in earlier years, newest year first. */
data class HomeMemories(val assets: List<AssetDto>, val yearsAgo: Int)
