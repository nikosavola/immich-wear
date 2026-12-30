package fi.nikosavola.immichwear.datalayer

import org.junit.Assert.assertEquals
import org.junit.Test

// The exchange itself is in ExchangeLoginTest. Looking up the watch needs Play Services.
class WatchLoginSenderTest {
  @Test
  fun `toOutcome maps a successful reply with stats`() {
    val payload =
      """{"success":true,"stats":{"total":7,"images":5,"videos":2}}""".encodeToByteArray()

    val outcome = toOutcome(immichJsonDecode(payload))

    assertEquals(LoginOutcome.Success(LoginStats(total = 7, images = 5, videos = 2)), outcome)
  }

  @Test
  fun `toOutcome maps a successful reply without stats`() {
    val payload = """{"success":true}""".encodeToByteArray()

    val outcome = toOutcome(immichJsonDecode(payload))

    assertEquals(LoginOutcome.Success(stats = null), outcome)
  }

  @Test
  fun `toOutcome maps a failure reply to its message`() {
    val payload = """{"success":false,"errorMessage":"Invalid API key"}""".encodeToByteArray()

    val outcome = toOutcome(immichJsonDecode(payload))

    assertEquals(LoginOutcome.Failure("Invalid API key"), outcome)
  }

  @Test
  fun `toOutcome falls back to a generic message when the watch sends none`() {
    val payload = """{"success":false}""".encodeToByteArray()

    val outcome = toOutcome(immichJsonDecode(payload))

    assertEquals(LoginOutcome.Failure("Unknown error"), outcome)
  }

  @Test
  fun `toOutcome maps malformed payloads to SendFailed instead of throwing`() {
    val outcome = toOutcome(immichJsonDecode("not json".encodeToByteArray()))

    assertEquals(LoginOutcome.SendFailed, outcome)
  }
}
