package fi.nikosavola.immichwear.ui.timeline

import fi.nikosavola.immichwear.data.FavoriteUpdate
import fi.nikosavola.immichwear.data.ImmichError
import fi.nikosavola.immichwear.data.ImmichResult
import fi.nikosavola.immichwear.data.TimelinePage
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.data.api.dto.AssetTypeEnum
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun asset(id: String) =
  AssetDto(
    id = id,
    type = AssetTypeEnum.IMAGE,
    originalFileName = "$id.jpg",
    localDateTime = "2026-01-01T00:00:00Z",
  )

private const val PAGE_SIZE = 2

@OptIn(ExperimentalCoroutinesApi::class)
class PagedAssetsTest {
  @After fun tearDown() = Dispatchers.resetMain()

  @Test
  fun `a page overlapping the previous one does not produce duplicate items`() = runTest {
    // A page fetched by number over a live, newest-first list can re-return items already seen
    // if new assets landed on the server in between - see loadPagedAssets' kdoc.
    val existing = listOf(asset("a1"), asset("a2"), asset("a3"))
    val overlappingPage = TimelinePage(items = listOf(asset("a3"), asset("a4")), nextPage = null)

    val state =
      loadPagedAssets(page = 2, existing = existing) { ImmichResult.Success(overlappingPage) }

    val loaded = state as TimelineUiState.Loaded
    assertEquals(listOf("a1", "a2", "a3", "a4"), loaded.items.map { it.id })
  }

  @Test
  fun `a successful page appends its items and carries the new nextPage`() = runTest {
    val page = TimelinePage(items = listOf(asset("a2")), nextPage = 3)

    val state =
      loadPagedAssets(page = 2, existing = listOf(asset("a1"))) { ImmichResult.Success(page) }

    val loaded = state as TimelineUiState.Loaded
    assertEquals(listOf("a1", "a2"), loaded.items.map { it.id })
    assertEquals(3, loaded.nextPage)
  }

  @Test
  fun `a result served from the offline cache carries isFromCache through to the UI state`() =
    runTest {
      val page = TimelinePage(items = listOf(asset("a1")), nextPage = null)

      val state =
        loadPagedAssets(page = null, existing = emptyList()) {
          ImmichResult.Success(page, fromCache = true)
        }

      assertEquals(true, (state as TimelineUiState.Loaded).isFromCache)
    }

  @Test
  fun `a failed later page keeps the photos and the page to try again`() = runTest {
    val state =
      loadPagedAssets(page = 2, existing = listOf(asset("a1"))) {
        ImmichResult.Failure(ImmichError.Offline)
      }

    assertEquals(
      TimelineUiState.Loaded(listOf(asset("a1")), nextPage = 2, loadMoreFailed = true),
      state,
    )
  }

  @Test
  fun `a photo leaves the favorites once it is no favorite, and none of the later ones is skipped`() =
    runTest(UnconfinedTestDispatcher()) {
      Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
      val updates = MutableSharedFlow<FavoriteUpdate>()
      var favorites = List(5) { asset("a$it") }
      val viewModel =
        PagedAssetsViewModel(
          fetch = { page ->
            val from = ((page ?: 1) - 1) * PAGE_SIZE
            val next = (page ?: 1) + 1
            val items = favorites.drop(from).take(PAGE_SIZE)
            ImmichResult.Success(
              TimelinePage(items, next.takeIf { from + PAGE_SIZE < favorites.size }),
            )
          },
          favoriteUpdates = updates,
        )

      fun shown() = (viewModel.uiState.value as TimelineUiState.Loaded).items.map { it.id }
      assertEquals(listOf("a0", "a1"), shown())

      updates.emit(FavoriteUpdate("a0", isFavorite = false))
      assertEquals(listOf("a1"), shown())
      updates.emit(FavoriteUpdate("a0", isFavorite = true))
      assertEquals(listOf("a0", "a1"), shown())

      updates.emit(FavoriteUpdate("a0", isFavorite = false))
      favorites = favorites.drop(1)
      viewModel.loadMore()
      assertEquals(listOf("a1", "a2", "a3", "a4"), shown())
    }

  @Test
  fun `a refresh keeps the photos until the new ones are there, or when they don't come`() =
    runTest(UnconfinedTestDispatcher()) {
      Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
      val answers = Channel<ImmichResult<TimelinePage>>()
      val viewModel = PagedAssetsViewModel(fetch = { answers.receive() })

      fun shown() = viewModel.uiState.value as TimelineUiState.Loaded
      answers.send(ImmichResult.Success(TimelinePage(listOf(asset("a1")), nextPage = 2)))

      viewModel.refresh()
      assertEquals(listOf(asset("a1")), shown().items)
      assertTrue(viewModel.isRefreshing.value)
      answers.send(ImmichResult.Success(TimelinePage(listOf(asset("a2"), asset("a1")), 2)))
      assertEquals(listOf(asset("a2"), asset("a1")), shown().items)
      assertFalse(viewModel.isRefreshing.value)

      val cached = TimelinePage(listOf(asset("a2")), nextPage = null)
      for (answer in
        listOf(
          ImmichResult.Success(cached, fromCache = true),
          ImmichResult.Success(cached, fromCache = true),
          ImmichResult.Failure(ImmichError.Offline),
        )) {
        viewModel.refresh()
        answers.send(answer)
        assertEquals(listOf(asset("a2"), asset("a1")), shown().items)
        assertEquals(2, shown().nextPage)
        assertTrue(shown().isFromCache)
      }
      viewModel.refresh()
      answers.send(ImmichResult.Failure(ImmichError.Offline))
      assertEquals(listOf(asset("a2"), asset("a1")), shown().items)
      assertTrue(shown().isFromCache)
      assertFalse(viewModel.isRefreshing.value)
    }
}
