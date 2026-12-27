package fi.nikosavola.immichwear.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.wear.compose.foundation.LocalScreenIsActive
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.pager.PagerState
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureAction
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureConfiguration
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureDefaults
import androidx.wear.compose.material3.onehandedgesture.OneHandedGesturePageIndicatorState
import androidx.wear.compose.material3.onehandedgesture.OneHandedGesturePriority
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureScrollIndicator
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureScrollIndicatorState
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureVerticalPageIndicator
import androidx.wear.compose.material3.onehandedgesture.oneHandedGesture
import androidx.wear.compose.material3.onehandedgesture.rememberOneHandedGestureConfiguration
import fi.nikosavola.immichwear.R
import kotlinx.coroutines.launch

// A double pinch only ever moves on in this app, because it is easily made by accident. It stops at
// the end, which is also reached while more photos load, where a jump to the start loses the place.

/** What a double pinch does on one screen. */
private class Pinch(
  val gesture: OneHandedGestureConfiguration,
  val label: String,
  val showHint: suspend () -> Unit,
  val move: suspend () -> Unit,
)

private val LocalPinches = staticCompositionLocalOf<MutableList<Pinch>?> { null }

/**
 * Listens for the double pinch on behalf of all screens in [content]. The library drops a gesture
 * by its id, so a screen that leaves would take along the gesture of the one that replaces it.
 */
@Composable
fun PinchHost(content: @Composable () -> Unit) {
  val pinches = remember { mutableStateListOf<Pinch>() }
  val scope = rememberCoroutineScope()
  val listener =
    pinches.lastOrNull()?.let { pinch ->
      Modifier.oneHandedGesture(
        gestureConfiguration = pinch.gesture,
        onGestureLabel = pinch.label,
        onGestureAvailable = { scope.launch { pinch.showHint() } },
        onGesture = pinch.move,
      )
    }
  CompositionLocalProvider(LocalPinches provides pinches) {
    Box(listener ?: Modifier, propagateMinConstraints = true) { content() }
  }
}

/** The scaffold of a screen with a list, which a double pinch scrolls. */
@Composable
fun ListScaffold(
  listState: TransformingLazyColumnState,
  content: @Composable BoxScope.(PaddingValues) -> Unit,
) {
  val gesture = rememberPinchGesture(id = "scroll")
  val hint = remember { OneHandedGestureScrollIndicatorState() }
  OnPinch(gesture, R.string.gesture_scroll_down, hint::showIndicator) {
    OneHandedGestureDefaults.scrollDown(listState, wrapAround = false)
  }
  ScreenScaffold(
    scrollState = listState,
    timeText = { ClockAtTop(listState) },
    scrollIndicator = {
      OneHandedGestureScrollIndicator(
        gestureConfiguration = gesture,
        indicatorState = hint,
        scrollState = listState,
        modifier = Modifier.align(Alignment.CenterEnd),
      )
    },
    content = content,
  )
}

/** The scaffold of the photos in [pagerState], where a double pinch goes on to the next one. */
@Composable
fun PhotoScaffold(
  pagerState: PagerState,
  isPinchEnabled: Boolean,
  content: @Composable BoxScope.(PaddingValues) -> Unit,
) {
  val gesture = rememberPinchGesture(id = "next-photo")
  val hint = remember { OneHandedGesturePageIndicatorState() }
  if (isPinchEnabled) {
    OnPinch(gesture, R.string.gesture_next_photo, hint::showIndicator) {
      OneHandedGestureDefaults.scrollToNextPage(pagerState, wrapAround = false)
    }
  }
  ScreenScaffold { contentPadding ->
    content(contentPadding)
    // Only for its hint at the gesture. Dots would lie over the photo and say little about where
    // it is among hundreds.
    Box(Modifier.align(Alignment.CenterEnd)) {
      OneHandedGestureVerticalPageIndicator(
        gestureConfiguration = gesture,
        indicatorState = hint,
        pagerState = pagerState,
        selectedColor = Color.Transparent,
        unselectedColor = Color.Transparent,
        backgroundColor = Color.Transparent,
      )
    }
  }
}

@Composable
private fun rememberPinchGesture(id: String) =
  rememberOneHandedGestureConfiguration(
    action = OneHandedGestureAction.Primary,
    gestureId = id,
    priority = OneHandedGesturePriority.Scrollable,
  )

@Composable
private fun OnPinch(
  gesture: OneHandedGestureConfiguration,
  @StringRes label: Int,
  showHint: suspend () -> Unit,
  move: suspend () -> Unit,
) {
  val pinches = LocalPinches.current
  val currentMove by rememberUpdatedState(move)
  val text = stringResource(label)
  // Two screens are there while one slides over the other.
  if (pinches != null && LocalScreenIsActive.current) {
    DisposableEffect(gesture, text) {
      val pinch = Pinch(gesture, text, showHint) { currentMove() }
      pinches += pinch
      onDispose { pinches -= pinch }
    }
  }
}
