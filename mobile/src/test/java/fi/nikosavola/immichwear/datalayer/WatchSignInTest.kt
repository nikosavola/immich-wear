package fi.nikosavola.immichwear.datalayer

import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val LOGIN = "POST /api/auth/login"
private const val CREATE_KEY = "POST /api/api-keys"
private const val DELETE_KEY = "DELETE /api/api-keys/key-1"
private const val LOGOUT = "POST /api/auth/logout"

private val PASSWORD = Credentials.Password(" demo@example.com ", " pass word ")
private val READY = WatchStatus.Ready("node-1", "Watch")
private val SUCCESS = LoginOutcome.Success(stats = null)

class WatchSignInTest {
  private val server = MockWebServer()
  private val answers =
    mutableMapOf(
      LOGIN to MockResponse().setResponseCode(201).setBody("""{"accessToken":"token"}"""),
      CREATE_KEY to
        MockResponse().setResponseCode(201).setBody("""{"secret":"new-key","id":"key-1"}"""),
      DELETE_KEY to MockResponse().setResponseCode(204),
      LOGOUT to MockResponse().setBody("""{"successful":true}"""),
    )
  private val requests = mutableListOf<String>()
  private val bodies = mutableListOf<String>()
  private val sent = mutableListOf<List<String>>()
  private val address
    get() = server.url("/").toString()

  @Before
  fun setUp() {
    server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
          val call = "${request.method} ${request.path}"
          requests += call
          bodies += request.body.readUtf8()
          return answers[call] ?: MockResponse().setResponseCode(404)
        }
      }
    server.start()
  }

  @After fun tearDown() = server.shutdown()

  private fun signIn(
    credentials: Credentials = PASSWORD,
    serverUrl: String = address,
    watch: WatchStatus = READY,
    outcome: LoginOutcome = SUCCESS,
  ): LoginOutcome = runBlocking {
    val signIn =
      WatchSignIn(
        findWatch = { watch },
        sendToWatch = { nodeId, url, key ->
          sent += listOf(nodeId, url, key)
          outcome
        },
      )
    signIn.signIn(serverUrl, credentials)
  }

  @Test
  fun `a password becomes a new key for the watch, and the session ends`() {
    assertEquals(SUCCESS, signIn(serverUrl = "${address}api"))

    assertEquals(listOf(listOf("node-1", address, "new-key")), sent)
    assertEquals(listOf(LOGIN, CREATE_KEY, LOGOUT), requests)
    // Spaces around an email address are a slip of the keyboard, those in a password are not.
    assertEquals("""{"email":"demo@example.com","password":" pass word "}""", bodies[0])
  }

  @Test
  fun `the new key may only do what the watch app does`() {
    val _ = signIn()

    assertEquals(
      """{"name":"Immich Wear","permissions":["user.read","asset.read","asset.view",""" +
        """"asset.update","asset.statistics","album.read","memory.read"]}""",
      bodies[1],
    )
  }

  @Test
  fun `an api key goes to the watch without the phone asking the server`() {
    assertEquals(SUCCESS, signIn(Credentials.ApiKey("pasted-key")))

    assertEquals(listOf(listOf("node-1", address, "pasted-key")), sent)
    assertTrue(requests.isEmpty())
  }

  @Test
  fun `without a watch no key is made`() {
    val watches = listOf(WatchStatus.NotConnected, WatchStatus.AppMissing("node-1", "Watch"))

    for (watch in watches) assertEquals(LoginOutcome.NoWatchFound, signIn(watch = watch))

    assertTrue(requests.isEmpty())
  }

  @Test
  fun `a key that the watch could not use is deleted again`() {
    for (outcome in
      listOf(LoginOutcome.Failure("Can't reach the server"), LoginOutcome.SendFailed)) {
      requests.clear()

      assertEquals(outcome, signIn(outcome = outcome))

      assertEquals(listOf(LOGIN, CREATE_KEY, DELETE_KEY, LOGOUT), requests)
    }
  }

  @Test
  fun `a key stays if the watch may be using it without having said so`() {
    assertEquals(LoginOutcome.NoReply, signIn(outcome = LoginOutcome.NoReply))

    assertEquals(listOf(LOGIN, CREATE_KEY, LOGOUT), requests)
  }

  @Test
  fun `a wrong password is told apart from an address without Immich`() {
    for (code in listOf(400, 401)) {
      answers[LOGIN] = MockResponse().setResponseCode(code)
      assertEquals(LoginOutcome.SignInFailed(SignInProblem.REFUSED), signIn())
    }

    answers[LOGIN] = MockResponse().setResponseCode(404)
    assertEquals(LoginOutcome.SignInFailed(SignInProblem.UNEXPECTED_ANSWER), signIn())

    answers[LOGIN] = MockResponse().setBody("<html></html>")
    assertEquals(LoginOutcome.SignInFailed(SignInProblem.UNEXPECTED_ANSWER), signIn())

    answers[LOGIN] = MockResponse().setResponseCode(204)
    assertEquals(LoginOutcome.SignInFailed(SignInProblem.UNEXPECTED_ANSWER), signIn())

    assertEquals(List(5) { LOGIN }, requests)
    assertTrue(sent.isEmpty())
  }

  @Test
  fun `a token that can't be sent back is an unexpected answer`() {
    answers[LOGIN] = MockResponse().setBody("""{"accessToken":"to\nken"}""")

    assertEquals(LoginOutcome.SignInFailed(SignInProblem.UNEXPECTED_ANSWER), signIn())

    assertEquals(listOf(LOGIN), requests)
  }

  @Test
  fun `the session also ends if the server makes no key`() {
    answers[CREATE_KEY] = MockResponse().setResponseCode(401)

    assertEquals(LoginOutcome.SignInFailed(SignInProblem.UNEXPECTED_ANSWER), signIn())

    assertEquals(listOf(LOGIN, CREATE_KEY, LOGOUT), requests)
  }

  @Test
  fun `a server that fails at tidying up doesn't spoil the sign-in`() {
    answers[LOGOUT] = MockResponse().setResponseCode(500)

    assertEquals(SUCCESS, signIn())
  }

  @Test
  fun `an unreachable server hints at http only if no scheme was typed`() {
    val host = "${server.hostName}:${server.port}"
    server.shutdown()

    assertEquals(
      LoginOutcome.SignInFailed(SignInProblem.UNREACHABLE),
      signIn(serverUrl = "http://$host"),
    )
    assertEquals(LoginOutcome.SignInFailed(SignInProblem.NO_HTTPS), signIn(serverUrl = host))
    for (address in listOf("ftp://$host", "http://", "my server")) {
      assertEquals(
        LoginOutcome.SignInFailed(SignInProblem.INVALID_ADDRESS),
        signIn(serverUrl = address),
      )
    }
  }

  @Test
  fun `http is only suggested when it could help`() {
    val untrusted = SSLHandshakeException("untrusted").apply { initCause(CertificateException()) }
    val otherName = SSLPeerUnverifiedException("other name")

    for (address in listOf("immich.example.com", "https://immich.example.com")) {
      assertEquals(SignInProblem.BAD_CERTIFICATE, connectionProblem(untrusted, address))
      assertEquals(SignInProblem.BAD_CERTIFICATE, connectionProblem(otherName, address))
      assertEquals(SignInProblem.UNREACHABLE, connectionProblem(UnknownHostException(), address))
      assertEquals(SignInProblem.UNREACHABLE, connectionProblem(SocketTimeoutException(), address))
    }
    // What a server says that only has http.
    val noTls = SSLException("Unsupported or unrecognized SSL message")
    assertEquals(SignInProblem.NO_HTTPS, connectionProblem(noTls, "192.168.1.5:2283"))
  }

  @Test
  fun `the session ends if the app is closed while the watch signs in`() = runBlocking {
    val reachedWatch = CompletableDeferred<Unit>()
    val signIn =
      WatchSignIn(
        findWatch = { READY },
        sendToWatch = { _, _, _ ->
          reachedWatch.complete(Unit)
          awaitCancellation()
        },
      )
    val job = launch {
      val _ = signIn.signIn(address, PASSWORD)
    }
    reachedWatch.await()

    job.cancelAndJoin()

    assertEquals(listOf(LOGIN, CREATE_KEY, LOGOUT), requests)
  }
}
