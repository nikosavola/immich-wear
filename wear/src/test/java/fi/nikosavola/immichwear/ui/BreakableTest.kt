package fi.nikosavola.immichwear.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class BreakableTest {
  @Test
  fun `addresses and file names wrap after their parts`() {
    assertEquals("someone@\u200Bexample.\u200Bcom", breakable("someone@example.com"))
    assertEquals("PXL_\u200B2026.\u200Bjpg", breakable("PXL_2026.jpg"))
  }
}
