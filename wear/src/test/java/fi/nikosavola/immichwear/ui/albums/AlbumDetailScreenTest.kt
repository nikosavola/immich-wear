package fi.nikosavola.immichwear.ui.albums

import androidx.compose.ui.test.junit4.v2.createComposeRule
import fi.nikosavola.immichwear.FakeImmich
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.string
import fi.nikosavola.immichwear.ui.timeline.PagedAssetsViewModel
import fi.nikosavola.immichwear.waitForText
import okhttp3.mockwebserver.MockResponse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AlbumDetailScreenTest {
  @get:Rule val composeRule = createComposeRule()

  @get:Rule internal val immich = FakeImmich()

  @Before
  fun setUp() {
    immich.connect()
  }

  private fun showAlbum(name: String) {
    immich.server.enqueue(MockResponse().setBody("""{"assets": {"items": [], "nextPage": null}}"""))
    val viewModel = PagedAssetsViewModel({ page -> immich.repository.albumAssets("al1", page) })
    composeRule.setContent {
      AlbumDetailScreen(
        albumName = name,
        viewModel = viewModel,
        onAssetClick = {},
        onNavigateToSettings = {},
      )
    }
  }

  @Test
  fun `an empty album shows the album-specific empty-state message under its name`() {
    showAlbum("Vacation")

    composeRule.waitForText(string(R.string.albums_detail_empty))
    composeRule.waitForText("Vacation")
  }

  @Test
  fun `an album without a name has the general title`() {
    showAlbum("")

    composeRule.waitForText(string(R.string.albums_title))
  }
}
