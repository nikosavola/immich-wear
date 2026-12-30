package fi.nikosavola.immichwear.datalayer

import fi.nikosavola.immichwear.data.api.ImmichApi
import fi.nikosavola.immichwear.data.api.ServerAccess
import fi.nikosavola.immichwear.data.api.createImmichClients
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException

private const val EMAIL = "test@example.org"
private const val HTTP_UNAUTHORIZED = 401

/** The sign-in against a server that scripts/immich_server.py has filled. Skipped without it. */
class RealServerSignInTest {
  private val url = System.getenv("IMMICH_TEST_URL").orEmpty()
  private val password = System.getenv("IMMICH_TEST_PASSWORD").orEmpty()
  private lateinit var keyForWatch: String

  @Before
  fun needsServer() {
    assumeTrue("IMMICH_TEST_URL is not set", url.isNotEmpty())
  }

  private fun signIn(
    password: String,
    outcome: LoginOutcome,
    serverUrl: String = url,
  ): LoginOutcome = runBlocking {
    val signIn =
      WatchSignIn(
        findWatch = { WatchStatus.Ready("node-1", "Watch") },
        sendToWatch = { _, _, key ->
          keyForWatch = key
          outcome
        },
      )
    signIn.signIn(serverUrl, Credentials.Password(EMAIL, password))
  }

  private fun <T> askAsWatch(request: suspend ImmichApi.() -> T): T = runBlocking {
    createImmichClients { ServerAccess("$url/", keyForWatch) }.api.request()
  }

  @Test
  fun `the key that the phone makes works on the watch`() {
    val success = LoginOutcome.Success(stats = null)

    assertEquals(success, signIn(password, success))

    assertEquals(EMAIL, askAsWatch { getCurrentUser() }.email)
    assertTrue(askAsWatch { getAssetStatistics() }.images > 0)
    assertTrue(askAsWatch { getAlbums() }.isNotEmpty())
  }

  @Test
  fun `the key is gone if the watch could not use it`() {
    val failure = LoginOutcome.Failure("Can't reach the server")

    assertEquals(failure, signIn(password, failure))

    val refused =
      assertThrows(HttpException::class.java) {
        val _ = askAsWatch { getCurrentUser() }
      }
    assertEquals(HTTP_UNAUTHORIZED, refused.code())
  }

  @Test
  fun `a server without https is recognized`() {
    assumeTrue("The server has https", url.startsWith("http://"))

    assertEquals(
      LoginOutcome.SignInFailed(SignInProblem.NO_HTTPS),
      signIn(password, LoginOutcome.SendFailed, serverUrl = url.removePrefix("http://")),
    )
  }

  @Test
  fun `a wrong password is refused`() {
    assertEquals(
      LoginOutcome.SignInFailed(SignInProblem.REFUSED),
      signIn("wrong", LoginOutcome.SendFailed),
    )
  }
}
