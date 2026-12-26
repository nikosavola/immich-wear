package fi.nikosavola.immichwear.datalayer

import android.content.Context
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** What happened after [WatchLoginSender.send] returned. */
sealed interface LoginOutcome {
  /**
   * [stats] is null if the watch's own follow-up stats fetch failed - the login still succeeded.
   */
  data class Success(val stats: LoginStats?) : LoginOutcome

  data class Failure(val message: String) : LoginOutcome

  /**
   * No node reachable is advertising [LOGIN_CAPABILITY] - Immich Wear isn't installed, or the watch
   * isn't currently connected.
   */
  data object NoWatchFound : LoginOutcome

  /** The message never got a reply within [RESULT_TIMEOUT_MS], or the send itself failed. */
  data object SendFailed : LoginOutcome
}

// The watch may need 10 seconds to connect to a slow server, 30 for its answer and 5 for the
// library counts, and the messages go over Bluetooth.
private const val RESULT_TIMEOUT_MS = 60_000L

/**
 * Sends [LoginRequest] to a paired watch running Immich Wear over the Wear OS Data Layer, and waits
 * for its [LoginResult] reply on [LOGIN_RESULT_PATH]. See PhoneLoginListenerService on the watch
 * side for the other end of this exchange.
 */
class WatchLoginSender(private val context: Context) {
  suspend fun send(serverUrl: String, apiKey: String): LoginOutcome {
    val capabilityClient = Wearable.getCapabilityClient(context)
    val messageClient = Wearable.getMessageClient(context)

    val nodeId =
      try {
        capabilityClient
          .getCapability(LOGIN_CAPABILITY, CapabilityClient.FILTER_REACHABLE)
          .await()
          .nodes
          .firstOrNull()
          ?.id
      } catch (e: ApiException) {
        null
      } ?: return LoginOutcome.NoWatchFound

    val payload = immichJsonEncode(LoginRequest(serverUrl = serverUrl, apiKey = apiKey))

    return exchangeLogin(messageClient, nodeId, payload)
  }
}

// internal (not private): a test can pass its own MessageClient, but not one of Play Services.
internal suspend fun exchangeLogin(
  messageClient: MessageClient,
  nodeId: String,
  payload: ByteArray,
): LoginOutcome =
  try {
    withTimeoutOrNull(RESULT_TIMEOUT_MS) { awaitResultAfterSending(messageClient, nodeId, payload) }
      ?: LoginOutcome.SendFailed
  } catch (e: ApiException) {
    LoginOutcome.SendFailed
  }

// The listener is registered before sendMessage() to avoid missing a reply that arrives before
// registration would otherwise complete.
private suspend fun awaitResultAfterSending(
  messageClient: MessageClient,
  nodeId: String,
  payload: ByteArray,
): LoginOutcome {
  val reply = CompletableDeferred<LoginOutcome>()
  val listener = MessageClient.OnMessageReceivedListener { event ->
    if (event.path == LOGIN_RESULT_PATH) reply.complete(toOutcome(event.data))
  }
  try {
    messageClient.addListener(listener).await()
    val _ = messageClient.sendMessage(nodeId, LOGIN_REQUEST_PATH, payload).await()
    return reply.await()
  } finally {
    messageClient.removeListener(listener)
  }
}

// internal (not private): unit-tested directly in WatchLoginSenderTest without needing Play
// Services, since it's the only piece of the phone->watch round trip that's a pure function.
internal fun toOutcome(payload: ByteArray): LoginOutcome {
  val result = immichJsonDecode(payload) ?: return LoginOutcome.SendFailed
  return if (result.success) {
    LoginOutcome.Success(stats = result.stats)
  } else {
    LoginOutcome.Failure(result.errorMessage ?: "Unknown error")
  }
}
