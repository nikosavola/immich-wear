package fi.nikosavola.immichwear.ui.albums

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.wear.compose.material3.Text
import fi.nikosavola.immichwear.FakeImmich
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.string
import fi.nikosavola.immichwear.waitForText
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

private const val MARKER = "clicked-marker"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AlbumsScreenTest {
  @get:Rule val composeRule = createComposeRule()

  @get:Rule internal val immich = FakeImmich()

  @Before
  fun setUp() {
    immich.connect()
  }

  @Test
  fun `an empty album list shows the empty-state message`() {
    immich.server.enqueue(MockResponse().setBody("[]"))
    val viewModel = AlbumsViewModel(immich.repository)

    composeRule.setContent {
      AlbumsScreen(viewModel = viewModel, onAlbumClick = {}, onNavigateToSettings = {})
    }

    composeRule.waitForText(string(R.string.albums_empty))
  }

  @Test
  fun `tapping an album invokes onAlbumClick with its id`() {
    immich.server.enqueue(
      MockResponse().setBody("""[{"id": "al1", "albumName": "Vacation", "assetCount": 3}]"""),
    )
    val viewModel = AlbumsViewModel(immich.repository)
    var clickedAlbumId by mutableStateOf<String?>(null)

    composeRule.setContent {
      AlbumsScreen(
        viewModel = viewModel,
        onAlbumClick = { clickedAlbumId = it.id },
        onNavigateToSettings = {},
      )
      if (clickedAlbumId != null) Text(text = MARKER)
    }
    composeRule.waitForText("Vacation")

    composeRule.onNodeWithText("Vacation").performClick()

    composeRule.waitForText(MARKER)
    assertTrue(clickedAlbumId == "al1")
  }
}
