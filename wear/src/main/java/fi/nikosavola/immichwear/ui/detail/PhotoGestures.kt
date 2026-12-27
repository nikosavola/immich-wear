package fi.nikosavola.immichwear.ui.detail

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.TransformableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.transformable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.center
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.unit.toSize
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private const val MIN_ZOOM = 1f
private const val MAX_ZOOM = 4f
private const val DOUBLE_TAP_ZOOM = 2.5f
private const val REVEAL_COMMIT_THRESHOLD = 0.5f
private val DIRECTION_DEADZONE = 12.dp

/** How far the photo on screen is zoomed, panned and dragged aside. */
@Stable
internal class PhotoMotion {
  var zoom by mutableFloatStateOf(MIN_ZOOM)
    private set

  var offset by mutableStateOf(Offset.Zero)
    private set

  /** From 0, where only the photo shows, to 1, where only its details do. */
  var reveal by mutableFloatStateOf(0f)
    private set

  /** The size of the screen, which a zoomed photo covers. */
  var size = IntSize.Zero

  val isZoomed: Boolean
    get() = zoom > MIN_ZOOM

  val transformableState = TransformableState { _, zoomChange, panChange, _ ->
    zoom = (zoom * zoomChange).coerceIn(MIN_ZOOM, MAX_ZOOM)
    moveTo(offset + panChange)
  }

  /** Zooms in on what is [at] this place, or out again. */
  suspend fun toggleZoom(at: Offset) {
    val fromCenter = at - size.center.toOffset()
    val target = if (isZoomed) MIN_ZOOM else DOUBLE_TAP_ZOOM
    animate(zoom, target) { value, _ ->
      zoom = value
      moveTo(if (target > MIN_ZOOM) fromCenter * (MIN_ZOOM - value) else offset)
    }
  }

  // No further than to the photo's edges.
  private fun moveTo(target: Offset) {
    val room = size.toSize() * ((zoom - MIN_ZOOM) / 2)
    offset =
      Offset(
        target.x.coerceIn(-room.width, room.width),
        target.y.coerceIn(-room.height, room.height),
      )
  }

  fun dragDetails(change: Float) {
    reveal = (reveal + change).coerceIn(0f, 1f)
  }

  /** Moves on to the closer end, and returns whether that shows the details. */
  suspend fun settleDetails(): Boolean {
    val target = if (reveal > REVEAL_COMMIT_THRESHOLD) 1f else 0f
    animate(reveal, target) { value, _ -> reveal = value }
    return target == 1f
  }

  fun hideDetails() {
    reveal = 0f
  }
}

// UNDECIDED and IGNORED both leave the drag unconsumed: UNDECIDED because it's still inside
// DIRECTION_DEADZONE, IGNORED because it resolved to something that isn't handled here (a vertical
// drag - VerticalPager, an ancestor, already claims those - a rightward drag, left alone so the
// NavHost's own back-swipe can claim it, or a pinch or a drag of a zoomed photo, which
// transformable handles).
private enum class PhotoGestureMode {
  UNDECIDED,
  HORIZONTAL_REVEAL,
  IGNORED,
}

/** Drags the details in from the right, zooms and pans, and handles single and double taps. */
internal fun Modifier.photoGestures(
  motion: PhotoMotion,
  captionState: PhotoCaptionState,
  coroutineScope: CoroutineScope,
  onShowDetails: () -> Unit,
): Modifier =
// canPan false while unzoomed means a single-finger drag isn't consumed here at all, letting the
// drag to the details below (or VerticalPager, for a vertical one) claim it instead. Two-finger
// pinch-zoom is unaffected by canPan.
onSizeChanged {
  motion.size = it
}
  .transformable(state = motion.transformableState, canPan = { motion.isZoomed })
  .pointerInput(motion) {
    awaitEachGesture {
      if (trackPhotoGesture(motion) == PhotoGestureMode.HORIZONTAL_REVEAL) {
        coroutineScope.launch { if (motion.settleDetails()) onShowDetails() }
      }
    }
  }
  .pointerInput(motion) {
    detectTapGestures(
      onTap = { captionState.toggle() },
      onDoubleTap = {
        captionState.hide()
        coroutineScope.launch { motion.toggleZoom(at = it) }
      },
    )
  }

// Tracks a single gesture from first touch to all-fingers-up, to pick out a leftward-horizontal
// drag once it clears a small deadzone. The details follow the finger from there on.
private suspend fun AwaitPointerEventScope.trackPhotoGesture(
  motion: PhotoMotion,
): PhotoGestureMode {
  awaitFirstDown(requireUnconsumed = false)
  val widthPx = size.width.toFloat()
  val deadzonePx = DIRECTION_DEADZONE.toPx()
  var step = GestureStep(PhotoGestureMode.UNDECIDED, Offset.Zero)
  var pressed: Boolean
  do {
    val event = awaitPointerEvent()
    step = handleGestureEvent(event, step, motion, widthPx, deadzonePx)
    pressed = event.changes.any { it.pressed }
  } while (pressed)
  return step.mode
}

private data class GestureStep(val mode: PhotoGestureMode, val totalDrag: Offset)

private fun handleGestureEvent(
  event: PointerEvent,
  step: GestureStep,
  motion: PhotoMotion,
  widthPx: Float,
  deadzonePx: Float,
): GestureStep {
  val panChange = event.calculatePan()
  val totalDrag = step.totalDrag + panChange
  val isPinch = event.changes.count { it.pressed } > 1
  val mode =
    when {
      step.mode != PhotoGestureMode.UNDECIDED -> step.mode
      isPinch || motion.isZoomed -> PhotoGestureMode.IGNORED
      else -> decideAxis(totalDrag, deadzonePx)
    }
  if (mode == PhotoGestureMode.HORIZONTAL_REVEAL) {
    motion.dragDetails(-panChange.x / widthPx)
    event.changes.forEach { if (it.positionChanged()) it.consume() }
  }
  return GestureStep(mode, totalDrag)
}

private fun decideAxis(totalDrag: Offset, deadzonePx: Float): PhotoGestureMode {
  if (abs(totalDrag.x) <= deadzonePx && abs(totalDrag.y) <= deadzonePx) {
    return PhotoGestureMode.UNDECIDED
  }
  return when {
    abs(totalDrag.y) >= abs(totalDrag.x) -> PhotoGestureMode.IGNORED
    totalDrag.x < 0 -> PhotoGestureMode.HORIZONTAL_REVEAL
    else -> PhotoGestureMode.IGNORED
  }
}
