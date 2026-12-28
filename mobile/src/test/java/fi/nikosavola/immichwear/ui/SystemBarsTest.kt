package fi.nikosavola.immichwear.ui

import androidx.core.view.WindowCompat
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class SystemBarsTest {
  private fun assertDarkIcons(expected: Boolean) {
    Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
      val window = controller.get().window
      val bars = WindowCompat.getInsetsController(window, window.decorView)
      assertEquals(expected, bars.isAppearanceLightStatusBars)
      assertEquals(expected, bars.isAppearanceLightNavigationBars)
    }
  }

  @Test fun `the bars have dark icons by day`() = assertDarkIcons(true)

  @Test
  @Config(qualifiers = "night")
  fun `the bars have light icons by night`() = assertDarkIcons(false)
}
