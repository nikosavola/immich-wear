package fi.nikosavola.immichwear.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.nikosavola.immichwear.data.ImmichRepository
import fi.nikosavola.immichwear.data.ImmichResult
import fi.nikosavola.immichwear.data.SettingsStore
import fi.nikosavola.immichwear.data.api.dto.MemoryDto
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Derived from [SettingsStore.settings] (not a one-shot read) so returning to Home after connecting
 * or signing out in Settings reflects the change immediately, with no manual refresh. Once
 * connected, also fetches the most recent photo and today's memories for Home's preview cards,
 * concurrently - collectLatest cancels both fetches if settings change again before they complete.
 * The app can stay in memory for days, so [onShown] fetches them again.
 */
class HomeViewModel(
  private val settingsStore: SettingsStore,
  private val repository: ImmichRepository,
  private val now: () -> LocalDateTime = LocalDateTime::now,
) : ViewModel() {
  private val mutableUiState = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
  val uiState: StateFlow<HomeUiState> = mutableUiState.asStateFlow()
  private val shownAt = MutableStateFlow(now())

  init {
    viewModelScope.launch {
      settingsStore.settings.collectLatest { settings ->
        if (settings.serverUrl != null && settings.apiKey != null) {
          mutableUiState.value =
            HomeUiState.Connected(expectsMemories = repository.expectsMemories())
          // Concurrent and published independently so a slow /api/memories can't hold back the
          // hero card. Both are children of this collectLatest block, so a settings change
          // cancels them together.
          coroutineScope {
            launch { refreshEvery({ it.truncatedTo(ChronoUnit.MINUTES) }, ::refreshHero) }
            launch { refreshEvery({ it.toLocalDate() }, ::refreshMemories) }
          }
        } else {
          mutableUiState.value = HomeUiState.NotConnected
        }
      }
    }
  }

  /** Called whenever Home comes to the front. */
  fun onShown() {
    shownAt.value = now()
  }

  // Refreshes at once, and when Home is shown in a later [period] than that of the last success.
  private suspend fun refreshEvery(
    period: (LocalDateTime) -> Any,
    refresh: suspend () -> Boolean,
  ) {
    var refreshedIn: Any? = null
    shownAt.map(period).collect { if (it != refreshedIn && refresh()) refreshedIn = it }
  }

  // Offline, the cache can only offer a photo as old as the one shown.
  private suspend fun refreshHero(): Boolean {
    val result = repository.latestAsset()
    val isLive = result is ImmichResult.Success && !result.fromCache
    if (result is ImmichResult.Success) {
      updateConnected { if (isLive || it.hero == null) it.copy(hero = result.value) else it }
    }
    return isLive
  }

  private suspend fun refreshMemories(): Boolean {
    val result = repository.memories()
    updateConnected {
      val memories =
        if (result is ImmichResult.Success) toHomeMemories(result.value) else it.memories
      it.copy(memories = memories, expectsMemories = false)
    }
    return result is ImmichResult.Success
  }

  private fun updateConnected(transform: (HomeUiState.Connected) -> HomeUiState.Connected) {
    mutableUiState.update { if (it is HomeUiState.Connected) transform(it) else it }
  }

  private fun toHomeMemories(memories: List<MemoryDto>): HomeMemories? {
    val newest = memories.firstOrNull { it.assets.isNotEmpty() } ?: return null
    val yearsAgo = now().year - newest.data.year
    return if (yearsAgo > 0) HomeMemories(memories.flatMap { it.assets }, yearsAgo) else null
  }
}
