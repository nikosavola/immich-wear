package fi.nikosavola.immichwear.ui

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.wear.compose.material3.TimeText

/**
 * The clock while [content] is at its top. The one of the scaffold comes back when scrolling stops,
 * over whatever is there then.
 */
@Composable
fun ClockAtTop(content: ScrollableState) {
  val isAtTop by remember(content) { derivedStateOf { !content.canScrollBackward } }
  if (isAtTop) TimeText()
}
