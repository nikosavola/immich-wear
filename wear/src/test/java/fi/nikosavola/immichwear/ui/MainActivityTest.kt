package fi.nikosavola.immichwear.ui

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.TestImmichApp
import fi.nikosavola.immichwear.ui.navigation.ImmichRoutes
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = TestImmichApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MainActivityTest {
  @get:Rule val composeRule = createEmptyComposeRule()

  private val context = ApplicationProvider.getApplicationContext<Context>()

  private fun assertOpensOn(destination: String, text: String) {
    val intent =
      Intent(context, MainActivity::class.java)
        .putExtra(ImmichRoutes.EXTRA_START_DESTINATION, destination)
    ActivityScenario.launch<MainActivity>(intent).use {
      composeRule.onNodeWithText(text).assertExists()
    }
  }

  @Test
  fun `the tile's tap opens the settings`() {
    assertOpensOn(ImmichRoutes.SETTINGS, context.getString(R.string.settings_title))
  }

  // Any app can start this activity.
  @Test
  fun `an unknown destination opens Home`() {
    assertOpensOn("nonsense", context.getString(R.string.home_not_connected))
  }
}
