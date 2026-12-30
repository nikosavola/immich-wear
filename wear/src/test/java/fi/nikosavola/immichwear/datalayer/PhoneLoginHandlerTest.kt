package fi.nikosavola.immichwear.datalayer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import fi.nikosavola.immichwear.FakeImmich
import fi.nikosavola.immichwear.data.api.immichJson
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val EMAIL = "user@example.com"

@RunWith(RobolectricTestRunner::class)
class PhoneLoginHandlerTest {
  @get:Rule internal val immich = FakeImmich()
  private lateinit var handler: PhoneLoginHandler

  @Before
  fun setUp() {
    handler =
      PhoneLoginHandler(immich.repository, ApplicationProvider.getApplicationContext<Context>())
  }

  private fun request(serverUrl: String, apiKey: String) =
    immichJson
      .encodeToString(
        LoginRequest.serializer(),
        LoginRequest(serverUrl = serverUrl, apiKey = apiKey, id = "attempt"),
      )
      .encodeToByteArray()

  private fun result(payload: ByteArray) =
    immichJson.decodeFromString(LoginResult.serializer(), payload.decodeToString())

  @Test
  fun `a valid request connects and replies with success and library stats`() = runBlocking {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    immich.server.enqueue(MockResponse().setBody("""{"total": 7, "images": 5, "videos": 2}"""))

    val reply = result(handler.handle(request(immich.url, "phone-key")))

    assertTrue(reply.success)
    assertNull(reply.errorMessage)
    assertEquals(LoginStats(total = 7, images = 5, videos = 2), reply.stats)
    assertEquals("attempt", reply.requestId)
    assertEquals(immich.url, immich.settingsStore.currentSettings().serverUrl)
  }

  @Test
  fun `a failed stats fetch still replies with success, just without stats`() = runBlocking {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    immich.server.enqueue(MockResponse().setResponseCode(500))

    val reply = result(handler.handle(request(immich.url, "phone-key")))

    assertTrue(reply.success)
    assertNull(reply.stats)
  }

  @Test
  fun `slow stats don't hold back the reply`() = runBlocking {
    immich.server.enqueue(MockResponse().setBody("""{"id": "u1", "email": "$EMAIL"}"""))
    immich.server.enqueue(
      MockResponse()
        .setBody("""{"total": 7, "images": 5, "videos": 2}""")
        .setHeadersDelay(1, TimeUnit.SECONDS),
    )
    val handler =
      PhoneLoginHandler(
        immich.repository,
        ApplicationProvider.getApplicationContext(),
        50.milliseconds,
      )

    val reply = result(handler.handle(request(immich.url, "phone-key")))

    assertTrue(reply.success)
    assertNull(reply.stats)
  }

  @Test
  fun `a rejected key replies with failure and does not persist credentials`() = runTest {
    immich.server.enqueue(MockResponse().setResponseCode(401))

    val reply = result(handler.handle(request(immich.url, "wrong-key")))

    assertFalse(reply.success)
    assertEquals("Invalid API key. Please connect again.", reply.errorMessage)
    assertEquals("attempt", reply.requestId)
    assertNull(immich.settingsStore.currentSettings().apiKey)
  }

  @Test
  fun `a malformed payload replies with failure instead of throwing`() = runTest {
    val reply = result(handler.handle("not json".encodeToByteArray()))

    assertFalse(reply.success)
  }
}
