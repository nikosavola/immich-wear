package fi.nikosavola.immichwear.ui.detail

import fi.nikosavola.immichwear.data.ImmichError
import fi.nikosavola.immichwear.data.api.dto.AssetDto

sealed interface AssetDetailUiState {
  data object Loading : AssetDetailUiState

  data class Error(val error: ImmichError) : AssetDetailUiState

  /**
   * [assets] is the list the user opened this asset from (timeline/album/favorites/memories), used
   * to page to the next/previous photo. [nextPage] lets
   * [fi.nikosavola.immichwear.ui.detail.AssetDetailViewModel.onPageSettled] fetch further pages
   * once [currentIndex] gets near the end of what's loaded so far.
   */
  data class Loaded(
    val assets: List<AssetDto>,
    val currentIndex: Int,
    val nextPage: Int? = null,
    val isLoadingMore: Boolean = false,
    val loadMoreFailed: Boolean = false,
    val isTogglingFavorite: Boolean = false,
    val hasFavoriteFailed: Boolean = false,
  ) : AssetDetailUiState {
    val asset: AssetDto
      get() = assets[currentIndex]
  }
}
