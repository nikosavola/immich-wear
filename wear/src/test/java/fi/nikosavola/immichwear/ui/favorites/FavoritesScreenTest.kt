package fi.nikosavola.immichwear.ui.favorites

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.wear.compose.material3.Text
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.data.FakeApiKeyCipher
import fi.nikosavola.immichwear.data.ImmichRepository
import fi.nikosavola.immichwear.data.SettingsStore
import fi.nikosavola.immichwear.data.api.createImmichClients
import fi.nikosavola.immichwear.ui.dateOf
import fi.nikosavola.immichwear.ui.nameOf
import fi.nikosavola.immichwear.ui.timeline.PagedAssetsViewModel
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

private const val API_KEY = "test-api-key"
private const val WAIT_TIMEOUT_MS = 5_000L
private const val CLICKED_MARKER = "clicked-marker"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FavoritesScreenTest {
  @get:Rule val composeRule = createComposeRule()

  @get:Rule val tempFolder = TemporaryFolder()

  private lateinit var server: MockWebServer
  private lateinit var settingsStore: SettingsStore
  private lateinit var repository: ImmichRepository

  @Before
  fun setUp() {
    server = MockWebServer()
    server.start()
    settingsStore =
      SettingsStore(
        PreferenceDataStoreFactory.create(
          produceFile = { tempFolder.newFile("settings.preferences_pb") }
        ),
        FakeApiKeyCipher(),
      )
    val clients =
      createImmichClients(
        apiKey = settingsStore.apiKeySupplier,
        serverBaseUrl = settingsStore.serverUrlSupplier,
      )
    repository = ImmichRepository(clients.api, settingsStore)
  }

  @After
  fun tearDown() {
    server.shutdown()
  }

  private fun connect() = runBlocking {
    settingsStore.setServerUrl(server.url("/").toString())
    settingsStore.setApiKey(API_KEY)
  }

  private fun string(@StringRes resId: Int): String =
    ApplicationProvider.getApplicationContext<Context>().getString(resId)

  private fun waitForText(text: String) {
    composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
      composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }
  }

  private fun waitForContentDescription(description: String) {
    composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
      composeRule.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()
    }
  }

  private fun assetJson(id: String) =
    """{"id": "$id", "type": "IMAGE", "originalFileName": "$id.jpg",""" +
      """ "localDateTime": "${dateOf(id)}"}"""

  @Test
  fun `an empty favorites list shows the empty-state message`() {
    connect()
    server.enqueue(MockResponse().setBody("""{"assets": {"items": [], "nextPage": null}}"""))
    val viewModel = PagedAssetsViewModel(repository::favorites)

    composeRule.setContent {
      FavoritesScreen(viewModel = viewModel, onAssetClick = {}, onNavigateToSettings = {})
    }

    waitForText(string(R.string.favorites_empty))
    assertEquals(true, server.takeRequest().body.readUtf8().contains("\"isFavorite\":true"))
  }

  @Test
  fun `tapping a thumbnail invokes onAssetClick with its id`() {
    connect()
    server.enqueue(
      MockResponse()
        .setBody("""{"assets": {"items": [${assetJson("asset-1")}], "nextPage": null}}""")
    )
    val viewModel = PagedAssetsViewModel(repository::favorites)
    var clickedAssetId by mutableStateOf<String?>(null)

    composeRule.setContent {
      FavoritesScreen(
        viewModel = viewModel,
        onAssetClick = { clickedAssetId = it },
        onNavigateToSettings = {},
      )
      if (clickedAssetId != null) Text(text = CLICKED_MARKER)
    }
    waitForContentDescription(nameOf("asset-1"))

    composeRule.onNodeWithContentDescription(nameOf("asset-1")).performClick()

    waitForText(CLICKED_MARKER)
    assertTrue(clickedAssetId == "asset-1")
  }
}
