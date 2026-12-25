package fi.nikosavola.immichwear.ui.detail

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

private const val LONGER_THAN_SHOWN_MILLIS = 60_000L

@RunWith(RobolectricTestRunner::class)
class PhotoCaptionTest {
  @get:Rule val composeRule = createComposeRule()

  private fun captionAfterAWhile(): PhotoCaptionState {
    lateinit var caption: PhotoCaptionState
    composeRule.setContent { caption = rememberPhotoCaptionState() }
    composeRule.mainClock.advanceTimeBy(LONGER_THAN_SHOWN_MILLIS)
    return caption
  }

  @Test
  fun `the caption leaves by itself`() {
    assertFalse(captionAfterAWhile().isVisible)
  }

  @Test
  fun `the caption stays while TalkBack is on, so its buttons can be reached`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val accessibility = context.getSystemService(AccessibilityManager::class.java)
    shadowOf(accessibility).setTouchExplorationEnabled(true)

    assertTrue(captionAfterAWhile().isVisible)
  }
}
