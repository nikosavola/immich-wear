package fi.nikosavola.immichwear

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ManifestComponentsTest {
  @Test
  fun `every activity and service in the manifest has a class`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val info =
      context.packageManager.getPackageInfo(
        context.packageName,
        PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES,
      )
    val names = info.activities.orEmpty().map { it.name } + info.services.orEmpty().map { it.name }

    val missing = names.filter { runCatching { Class.forName(it) }.isFailure }

    assertTrue("Declared but not compiled: $missing", missing.isEmpty())
    assertEquals(
      BuildConfig.SUPPORTS_PHONE_LOGIN,
      names.any { it.endsWith(".PhoneLoginListenerService") },
    )
  }
}
