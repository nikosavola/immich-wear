package fi.nikosavola.immichwear.ui

import android.content.Context
import androidx.core.view.WindowCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class SystemBarsTest {
  // Robolectric doesn't know where the app under test came from, and throws when asked.
  @Before
  fun installApp() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    shadowOf(context.packageManager).setInstallSourceInfo(context.packageName, null, null)
  }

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
