package fi.nikosavola.immichwear.ux

import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.platform.InspectableValue
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.wear.compose.material3.onehandedgesture.OneHandedGestureAction

/**
 * What a double pinch does in the window on top. No JVM test can make the gesture itself, since
 * only a watch with Wear OS 7 hands it to the library, so this reads the library's own modifiers.
 */
internal fun AndroidComposeTestRule<*, *>.pinchActions(): List<suspend () -> Unit> =
  topWindow()
    .fetchSemanticsNode()
    .tree()
    .flatMap { node -> generateSequence<LayoutInfo>(node.layoutInfo) { it.parentInfo } }
    .distinct()
    .flatMap { layout -> layout.getModifierInfo().map { it.modifier } }
    .filterIsInstance<InspectableValue>()
    .filter { gesture ->
      gesture.nameFallback == "GestureElement" &&
        gesture.inspectableElements.any {
          it.name == "action" && it.value == OneHandedGestureAction.Primary
        }
    }
    .map(::actionOf)

@Suppress("UNCHECKED_CAST")
private fun actionOf(gesture: InspectableValue): suspend () -> Unit =
  gesture.javaClass.getDeclaredField("onGesture").run {
    isAccessible = true
    get(gesture) as suspend () -> Unit
  }
