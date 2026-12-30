package fi.nikosavola.immichwear.datalayer

import fi.nikosavola.immichwear.data.api.ImmichApi
import fi.nikosavola.immichwear.data.api.ServerAccess
import fi.nikosavola.immichwear.data.api.createImmichClients
import fi.nikosavola.immichwear.data.api.dto.ApiKeyRequest
import fi.nikosavola.immichwear.data.api.dto.PasswordLogin
import fi.nikosavola.immichwear.data.api.dto.SessionDto
import fi.nikosavola.immichwear.data.api.hasScheme
import fi.nikosavola.immichwear.data.api.normalizeServerUrl
import java.io.IOException
import java.net.ConnectException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlinx.coroutines.nonCancellable
import retrofit2.HttpException

private const val API_KEY_NAME = "Immich Wear"

// All that the watch asks a server for. The README has the same list.
private val API_KEY_PERMISSIONS =
  listOf(
    "user.read",
    "asset.read",
    "asset.view",
    "asset.update",
    "asset.statistics",
    "album.read",
    "memory.read",
  )

// Immich answers 400 to an email address that isn't one.
private val LOGIN_REFUSED = setOf(400, 401)

/** How someone proves to the server who they are. */
sealed interface Credentials {
  class Password(val email: String, val password: String) : Credentials

  class ApiKey(val key: String) : Credentials
}

/** Why the phone itself couldn't sign in, before the watch had a part in it. */
enum class SignInProblem {
  REFUSED,
  INVALID_ADDRESS,
  UNREACHABLE,

  /** Like [UNREACHABLE], for an address typed without a scheme, which only https was tried for. */
  NO_HTTPS,

  /** The server's certificate is self-signed, expired or for another address. */
  BAD_CERTIFICATE,
  UNEXPECTED_ANSWER,
}

private class SignInException(val problem: SignInProblem) : Exception()

/**
 * Signs a watch in. The watch only ever gets an API key: with a password, this makes a key for it
 * on the server and forgets the password.
 */
class WatchSignIn(
  private val findWatch: suspend () -> WatchStatus,
  private val sendToWatch:
    suspend (nodeId: String, serverUrl: String, apiKey: String) -> LoginOutcome,
) {
  suspend fun signIn(serverUrl: String, credentials: Credentials): LoginOutcome {
    // First, or every try without a watch would leave another key on the server.
    val watch = findWatch() as? WatchStatus.Ready ?: return LoginOutcome.NoWatchFound
    return when (credentials) {
      is Credentials.ApiKey -> sendToWatch(watch.nodeId, serverUrl, credentials.key)
      is Credentials.Password ->
        try {
          signInWithPassword(watch.nodeId, serverUrl, credentials)
        } catch (e: SignInException) {
          LoginOutcome.SignInFailed(e.problem)
        }
    }
  }

  private suspend fun signInWithPassword(
    nodeId: String,
    typedUrl: String,
    credentials: Credentials.Password,
  ): LoginOutcome {
    val serverUrl =
      normalizeServerUrl(typedUrl) ?: throw SignInException(SignInProblem.INVALID_ADDRESS)
    val api = createImmichClients { ServerAccess(serverUrl, apiKey = null) }.api
    val login = PasswordLogin(credentials.email.trim(), credentials.password)
    val session = request(typedUrl, refusals = LOGIN_REFUSED) { api.login(login) }
    try {
      return sendNewKey(api, session, nodeId, serverUrl)
    } finally {
      bestEffort { api.logout(session.authorization) }
    }
  }

  private suspend fun sendNewKey(
    api: ImmichApi,
    session: SessionDto,
    nodeId: String,
    serverUrl: String,
  ): LoginOutcome {
    val wanted = ApiKeyRequest(API_KEY_NAME, API_KEY_PERMISSIONS)
    val key = request(serverUrl) { api.createApiKey(session.authorization, wanted) }
    val outcome = sendToWatch(nodeId, serverUrl, key.secret)
    // Not after NoReply, when the watch may be using it.
    val isUnused = outcome is LoginOutcome.Failure || outcome is LoginOutcome.SendFailed
    val keyId = key.keyId
    if (isUnused && keyId != null) {
      bestEffort { api.deleteApiKey(session.authorization, keyId) }
    }
    return outcome
  }
}

private suspend fun <T> request(
  serverUrl: String,
  refusals: Set<Int> = emptySet(),
  block: suspend () -> T,
): T {
  val problem =
    try {
      return block()
    } catch (e: HttpException) {
      if (e.code() in refusals) SignInProblem.REFUSED else SignInProblem.UNEXPECTED_ANSWER
    } catch (e: IllegalArgumentException) {
      // Not JSON, or a token that doesn't fit in a header.
      SignInProblem.UNEXPECTED_ANSWER
    } catch (_: KotlinNullPointerException) {
      // How Retrofit reports a 204.
      SignInProblem.UNEXPECTED_ANSWER
    } catch (e: IOException) {
      connectionProblem(e, serverUrl)
    }
  throw SignInException(problem)
}

// NO_HTTPS makes people send their password unencrypted, so only when http is likely all there is.
// internal (not private): a test server with a bad certificate needs another library.
internal fun connectionProblem(error: IOException, typedUrl: String): SignInProblem {
  val causes = generateSequence<Throwable>(error) { it.cause }
  val isCertificate =
    error is SSLPeerUnverifiedException ||
      causes.any { it is CertificateException || it is CertPathValidatorException }
  val isNotHttps = error is SSLException || error is ConnectException
  return when {
    isCertificate -> SignInProblem.BAD_CERTIFICATE
    isNotHttps && !hasScheme(typedUrl) -> SignInProblem.NO_HTTPS
    else -> SignInProblem.UNREACHABLE
  }
}

// For tidying up on the server, also after the app was closed. How it goes changes nothing.
private suspend fun bestEffort(block: suspend () -> Unit) = nonCancellable {
  try {
    block()
  } catch (e: HttpException) {
    // Nothing that the user could do about it.
  } catch (e: IOException) {
    // The same.
  } catch (e: IllegalArgumentException) {
    // The same.
  }
}
