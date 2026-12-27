package fi.nikosavola.immichwear.ui

import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.data.ImmichError
import org.junit.Assert.assertEquals
import org.junit.Test

class ImmichErrorMessagesTest {
  @Test
  fun `a proxy that can't reach Immich says the server isn't answering`() {
    listOf(502, 503, 504).forEach { code ->
      assertEquals(R.string.error_server_down, errorMessageRes(ImmichError.Http(code)))
    }
  }

  @Test
  fun `a key with too few permissions is told apart from a wrong one`() {
    assertEquals(R.string.error_forbidden, errorMessageRes(ImmichError.Http(403)))
  }

  @Test
  fun `other answers keep their code`() {
    listOf(500, 505, 429).forEach { code ->
      assertEquals(R.string.error_http, errorMessageRes(ImmichError.Http(code)))
    }
  }
}
