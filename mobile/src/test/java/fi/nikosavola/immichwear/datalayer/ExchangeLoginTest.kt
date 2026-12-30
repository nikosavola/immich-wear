package fi.nikosavola.immichwear.datalayer

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.GoogleApi
import com.google.android.gms.common.api.Status
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val WATCH = "watch-node"
private val request = LoginRequest("https://immich.example.com", "key", id = "second")

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ExchangeLoginTest {
  @Test
  fun `the watch's reply is the outcome`() = runTest {
    val client = FakeMessageClient {
      receive("/some/other/path", "")
      receive(LOGIN_RESULT_PATH, """{"success":true}""")
      Tasks.forResult(1)
    }

    val outcome = exchangeLogin(client, WATCH, request)

    assertEquals(LoginOutcome.Success(stats = null), outcome)
    assertEquals(listOf(WATCH to LOGIN_REQUEST_PATH), client.sent)
    assertTrue(client.listeners.isEmpty())
  }

  @Test
  fun `a request that can't be sent fails at once`() = runTest {
    val client = FakeMessageClient {
      Tasks.forException(ApiException(Status(CommonStatusCodes.NETWORK_ERROR)))
    }

    val outcome = exchangeLogin(client, WATCH, request)

    assertEquals(LoginOutcome.SendFailed, outcome)
    assertEquals(0L, currentTime)
    assertTrue(client.listeners.isEmpty())
  }

  @Test
  fun `the reply of a watch on a slow server still counts`() = runTest {
    val client = FakeMessageClient {
      backgroundScope.launch {
        delay(45.seconds)
        receive(LOGIN_RESULT_PATH, """{"success":true}""")
      }
      Tasks.forResult(1)
    }

    assertEquals(LoginOutcome.Success(stats = null), exchangeLogin(client, WATCH, request))
  }

  @Test
  fun `the late reply to an earlier attempt isn't taken for this one's`() = runTest {
    val client = FakeMessageClient {
      receive(LOGIN_RESULT_PATH, """{"success":false,"errorMessage":"old","requestId":"first"}""")
      receive(LOGIN_RESULT_PATH, """{"success":true,"requestId":"second"}""")
      Tasks.forResult(1)
    }

    assertEquals(LoginOutcome.Success(stats = null), exchangeLogin(client, WATCH, request))
  }

  @Test
  fun `a watch that never replies is given up on`() = runTest {
    val client = FakeMessageClient { Tasks.forResult(1) }

    val outcome = exchangeLogin(client, WATCH, request)

    assertEquals(LoginOutcome.SendFailed, outcome)
    assertTrue(client.listeners.isEmpty())
  }
}

private class FakeMessageClient(private val onSend: FakeMessageClient.() -> Task<Int>) :
  MessageClient(
    ApplicationProvider.getApplicationContext<Context>(),
    GoogleApi.Settings.DEFAULT_SETTINGS,
  ) {
  val listeners = mutableListOf<OnMessageReceivedListener>()
  val sent = mutableListOf<Pair<String, String>>()

  fun receive(path: String, payload: String) {
    val event =
      object : MessageEvent {
        override fun getPath() = path

        override fun getData() = payload.encodeToByteArray()

        override fun getRequestId() = 1

        override fun getSourceNodeId() = WATCH
      }
    listeners.toList().forEach { it.onMessageReceived(event) }
  }

  override fun addListener(listener: OnMessageReceivedListener): Task<Void> {
    listeners += listener
    return Tasks.forResult(null)
  }

  override fun removeListener(listener: OnMessageReceivedListener): Task<Boolean> =
    Tasks.forResult(listeners.remove(listener))

  override fun sendMessage(nodeId: String, path: String, data: ByteArray?): Task<Int> {
    sent += nodeId to path
    return onSend()
  }

  override fun addListener(
    listener: OnMessageReceivedListener,
    uri: Uri,
    filterType: Int,
  ): Task<Void> = error("not used")

  override fun sendRequest(nodeId: String, path: String, data: ByteArray?): Task<ByteArray> =
    error("not used")

  override fun addRpcService(service: RpcService, path: String): Task<Void> = error("not used")

  override fun addRpcService(service: RpcService, path: String, nodeId: String): Task<Void> =
    error("not used")

  override fun removeRpcService(service: RpcService): Task<Boolean> = error("not used")
}
