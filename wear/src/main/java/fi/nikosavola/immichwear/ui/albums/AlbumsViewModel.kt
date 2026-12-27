package fi.nikosavola.immichwear.ui.albums

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.nikosavola.immichwear.data.ImmichRepository
import fi.nikosavola.immichwear.data.ImmichResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AlbumsViewModel(private val repository: ImmichRepository) : ViewModel() {
  private val mutableUiState = MutableStateFlow<AlbumsUiState>(AlbumsUiState.Loading)
  val uiState: StateFlow<AlbumsUiState> = mutableUiState.asStateFlow()
  private val mutableIsRefreshing = MutableStateFlow(false)
  val isRefreshing: StateFlow<Boolean> = mutableIsRefreshing.asStateFlow()

  init {
    load()
  }

  fun load(): Job = viewModelScope.launch {
    mutableUiState.value = AlbumsUiState.Loading
    mutableUiState.value = fetch()
  }

  /** Fetches the albums again, while the ones that are there stay. */
  fun refresh(): Job = viewModelScope.launch {
    mutableIsRefreshing.value = true
    mutableUiState.value = fetch()
    mutableIsRefreshing.value = false
  }

  private suspend fun fetch(): AlbumsUiState =
    when (val result = repository.albums()) {
      is ImmichResult.Success -> AlbumsUiState.Loaded(result.value)
      is ImmichResult.Failure -> AlbumsUiState.Error(result.error)
    }
}
