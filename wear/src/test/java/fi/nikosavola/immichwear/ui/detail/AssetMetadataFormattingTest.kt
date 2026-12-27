package fi.nikosavola.immichwear.ui.detail

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.data.api.dto.AssetTypeEnum
import fi.nikosavola.immichwear.data.api.dto.ExifInfoDto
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
  fun `numbers stay on the line of their units`() {
    val photo =
      AssetDto(
        id = "a1",
        type = AssetTypeEnum.IMAGE,
        originalFileName = "a1.jpg",
        localDateTime = "2026-01-01T00:00:00Z",
        exifInfo =
          ExifInfoDto(
            lensModel = "Back camera 6.9mm f/1.68",
            exifImageWidth = 4080,
            exifImageHeight = 3072,
            fileSizeInByte = 4_712_331,
            iso = 64,
          ),
      )

    assertEquals(
      listOf(
        "Back camera 6.9mm f/\u20601.68",
        "ISO\u00A064",
        "4080\u00A0×\u00A03072 · 4.5\u00A0MB",
        "a1.\u200Bjpg",
      ),
      photoFacts(photo),
    )
  }

  @Test
  fun `an unexpected date is shown as it is`() {
    assertEquals("sometime", takenAt("sometime"))
  }
}
