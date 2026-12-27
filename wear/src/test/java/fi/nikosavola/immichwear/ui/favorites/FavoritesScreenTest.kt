package fi.nikosavola.immichwear.ui.favorites

import androidx.compose.ui.test.junit4.v2.createComposeRule
import fi.nikosavola.immichwear.FakeImmich
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.string
import fi.nikosavola.immichwear.ui.dateOf
import fi.nikosavola.immichwear.ui.timeline.PagedAssetsViewModel
import fi.nikosavola.immichwear.waitForText
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

private const val CLICKED_MARKER = "clicked-marker"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FavoritesScreenTest {
  @get:Rule val composeRule = createComposeRule()

  @get:Rule internal val immich = FakeImmich()

  private fun assetJson(id: String) =
    """{"id": "$id", "type": "IMAGE", "originalFileName": "$id.jpg",""" +
      """ "localDateTime": "${dateOf(id)}"}"""

  @Test
  fun `an empty favorites list shows the empty-state message`() {
    immich.connect()
    immich.server.enqueue(MockResponse().setBody("""{"assets": {"items": [], "nextPage": null}}"""))
    val viewModel = PagedAssetsViewModel(immich.repository::favorites)

    composeRule.setContent {
      FavoritesScreen(viewModel = viewModel, onAssetClick = {}, onNavigateToSettings = {})
    }

    composeRule.waitForText(string(R.string.favorites_empty))
    assertEquals(true, immich.server.takeRequest().body.readUtf8().contains("\"isFavorite\":true"))
  }
}
