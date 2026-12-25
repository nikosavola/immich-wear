package fi.nikosavola.immichwear.ui.detail

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.time.Year
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS")
class AssetMetadataFormattingTest {
  private val context = ApplicationProvider.getApplicationContext<Context>()

  // Newer Android versions put a narrow no-break space before AM and PM.
  private fun takenAt(date: String) = formatTakenAt(context, date).replace('\u202F', ' ')

  @Test
  fun `a photo from another year shows its year`() {
    assertEquals("May 3, 2019, 6:07 PM", takenAt("2019-05-03T18:07:00.000Z"))
  }

  @Test
  fun `a photo from this year shows its weekday and no year`() {
    val year = Year.now().value
    val taken = takenAt("$year-01-15T09:30:00.000Z")

    assertEquals(false, "$year" in taken)
    assertEquals(true, Regex("""^\w{3}, Jan 15, 9:30 AM$""").matches(taken))
  }

  @Test
  fun `an unexpected date is shown as it is`() {
    assertEquals("sometime", takenAt("sometime"))
  }
}
