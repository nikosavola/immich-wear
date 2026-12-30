package fi.nikosavola.immichwear.datalayer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class WatchStoreTest {
  private val context = ApplicationProvider.getApplicationContext<Context>()

  private fun assertMatches(expected: Boolean, installer: String?) {
    shadowOf(context.packageManager).setInstallSourceInfo(context.packageName, installer, installer)
    assertEquals(expected, WatchStore(context).matchesThisApp)
  }

  @Test
  fun `the store has the other half of an app that came from it`() =
    assertMatches(true, installer = "com.android.vending")

  @Test
  fun `the store doesn't have the other half of an app from elsewhere`() {
    assertMatches(false, installer = "org.fdroid.fdroid")
    assertMatches(false, installer = null)
  }
}
