package fi.nikosavola.immichwear.ux

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureAction
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureConfiguration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val GESTURES = "androidx.wear.compose.material3.onehandedgesture"
private const val FRAME_NANOS = 16_000_000L
private const val MAX_FRAMES = 300

/**
 * What a double pinch does in the window on top. Only a watch with Wear OS 7 makes the gesture, so
 * this reads what the library would then call from its own list, which has no public access.
 */
internal fun AndroidComposeTestRule<*, *>.pinchActions(): List<suspend () -> Unit> {
  waitForIdle()
  val view = (topWindow().fetchSemanticsNode().root as ViewRootForTest).view
  val manager =
    Class.forName("$GESTURES.OneHandedGestureManagerKt").read(null, "cachedGestureManager")
  val gesturesByView = checkNotNull(manager).read("gestureRegistries") as Map<*, *>
  // A window without any gesture isn't in it.
  val gestures = gesturesByView[view]?.let { it.read("registeredGestures") as List<*> }
  return gestures.orEmpty().filterNotNull().mapNotNull(::primaryAction)
}

@Suppress("UNCHECKED_CAST")
private fun primaryAction(gesture: Any): (suspend () -> Unit)? {
  val configuration = gesture.read("gestureConfiguration") as OneHandedGestureConfiguration
  val isActive = gesture.read("isActive") as () -> Boolean
  val action = gesture.read("onGesture") as suspend (Offset) -> Unit
  return suspend { action(Offset.Zero) }
    .takeIf { configuration.action == OneHandedGestureAction.Primary && isActive() }
}

private fun Any.read(field: String): Any? = javaClass.read(this, field)

private fun Class<*>.read(target: Any?, field: String): Any? =
  getDeclaredField(field).run {
    isAccessible = true
    get(target)
  }

// Has its own frames, because those of the main thread stop with the first test that used them.
internal fun AndroidComposeTestRule<*, *>.pinch() {
  val action = pinchActions().single()
  val frames = BroadcastFrameClock()
  val gesture = CoroutineScope(Dispatchers.Main.immediate + frames).launch { action() }
  repeat(MAX_FRAMES) { frame ->
    if (gesture.isCompleted) return
    runOnUiThread { frames.sendFrame(frame * FRAME_NANOS) }
    waitForIdle()
  }
  error("The gesture didn't come to an end")
}
