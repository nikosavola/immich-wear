package fi.nikosavola.immichwear

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider

internal const val WAIT_TIMEOUT_MS = 5_000L

internal fun string(@StringRes resId: Int, vararg formatArgs: Any): String =
  ApplicationProvider.getApplicationContext<Context>().getString(resId, *formatArgs)

internal fun ComposeTestRule.waitForText(text: String) =
  waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
    onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
  }

internal fun ComposeTestRule.waitForContentDescription(description: String) =
  waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
    onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()
  }
