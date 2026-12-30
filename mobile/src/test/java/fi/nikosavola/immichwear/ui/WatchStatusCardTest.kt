package fi.nikosavola.immichwear.ui

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.datalayer.WatchStatus
import fi.nikosavola.immichwear.ui.theme.LoginTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val NODE = "node-1"
private const val WATCH = "Pixel Watch"

@RunWith(RobolectricTestRunner::class)
class WatchStatusCardTest {
  @get:Rule val composeRule = createComposeRule()

  private fun string(resId: Int, vararg args: Any): String =
    ApplicationProvider.getApplicationContext<Context>().getString(resId, *args)

  private fun show(status: WatchStatus, openStore: (suspend (String) -> Boolean)? = { true }) {
    composeRule.setContent { LoginTheme { WatchStatusCard(status, openStore) } }
  }

  @Test
  fun `a watch with the app is named`() {
    show(WatchStatus.Ready(NODE, WATCH))

    composeRule.onNodeWithText(string(R.string.watch_ready, WATCH)).assertExists()
    composeRule.onAllNodesWithText(string(R.string.watch_install_button)).assertCountEquals(0)
  }

  @Test
  fun `without a watch there is nothing to install on`() {
    show(WatchStatus.NotConnected)

    composeRule.onNodeWithText(string(R.string.watch_not_connected)).assertExists()
    composeRule.onAllNodesWithText(string(R.string.watch_install_button)).assertCountEquals(0)
  }

  @Test
  fun `the store opens on the watch that lacks the app`() {
    val opened = mutableListOf<String>()
    show(WatchStatus.AppMissing(NODE, WATCH)) { opened.add(it) }

    composeRule.onNodeWithText(string(R.string.watch_install_button)).performClick()

    composeRule.onNodeWithText(string(R.string.watch_store_opened)).assertExists()
    assertEquals(listOf(NODE), opened)
  }

  @Test
  fun `a store that doesn't open says how to find the app by hand`() {
    show(WatchStatus.AppMissing(NODE, WATCH)) { false }

    composeRule.onNodeWithText(string(R.string.watch_install_button)).performClick()

    composeRule.onNodeWithText(string(R.string.watch_store_failed)).assertExists()
  }

  @Test
  fun `an app that isn't from the store doesn't send the watch there`() {
    show(WatchStatus.AppMissing(NODE, WATCH), openStore = null)

    composeRule.onNodeWithText(string(R.string.watch_app_missing_same_source, WATCH)).assertExists()
    composeRule.onAllNodesWithText(string(R.string.watch_install_button)).assertCountEquals(0)
  }
}
