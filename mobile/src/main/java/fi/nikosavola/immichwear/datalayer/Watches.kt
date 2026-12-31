package fi.nikosavola.immichwear.datalayer

import android.content.Context
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.tasks.await

private val LOOK_AGAIN_AFTER = 3.seconds

/** What the phone knows of the watch before anything is sent to it. */
sealed interface WatchStatus {
  data object Checking : WatchStatus

  data object NotConnected : WatchStatus

  /** A watch is connected, but no Immich Wear on it answers to this app. */
  data class AppMissing(val nodeId: String, val name: String) : WatchStatus

  data class Ready(val nodeId: String, val name: String) : WatchStatus
}

/** Looks for a connected watch, and for one that advertises [LOGIN_CAPABILITY]. */
class Watches(context: Context) {
  private val capabilityClient = Wearable.getCapabilityClient(context)
  private val nodeClient = Wearable.getNodeClient(context)

  val status: Flow<WatchStatus> = lookRepeatedly(::find)

  suspend fun find(): WatchStatus =
    try {
      val withApp =
        capabilityClient
          .getCapability(LOGIN_CAPABILITY, CapabilityClient.FILTER_REACHABLE)
          .await()
          .nodes
      watchStatus(withApp, connected = nodeClient.connectedNodes.await())
    } catch (e: ApiException) {
      WatchStatus.NotConnected
    }
}

// Nothing tells when a watch without the app connects or leaves.
// internal (not private), like the next: Play Services can't be asked in a unit test.
internal fun lookRepeatedly(find: suspend () -> WatchStatus): Flow<WatchStatus> = flow {
  while (true) {
    emit(find())
    delay(LOOK_AGAIN_AFTER)
  }
}

internal fun watchStatus(withApp: Collection<Node>, connected: Collection<Node>): WatchStatus {
  val ready = withApp.nearest()
  val other = connected.nearest()
  return when {
    ready != null -> WatchStatus.Ready(ready.id, ready.displayName)
    other != null -> WatchStatus.AppMissing(other.id, other.displayName)
    else -> WatchStatus.NotConnected
  }
}

private fun Collection<Node>.nearest(): Node? = firstOrNull { it.isNearby } ?: firstOrNull()
