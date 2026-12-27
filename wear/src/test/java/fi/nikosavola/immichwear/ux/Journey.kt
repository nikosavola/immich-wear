package fi.nikosavola.immichwear.ux

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.toSize
import java.io.File

private const val MAX_SWIPES = 30
private const val AWAIT_MILLIS = 10_000L
private const val SWIPE_MILLIS = 300L
private const val CAPTION_HEIGHT = 44
private const val GAP = 12
private const val COLUMNS = 4

/** What a screen reader would say for this element. */
internal fun SemanticsNode.spokenLabel(): String? =
  (config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
      config.getOrNull(SemanticsProperties.ContentDescription).orEmpty())
    .joinToString()
    .takeIf { it.isNotBlank() }

// Some layouts keep a second copy of their content only to measure it, which is never placed.
internal fun SemanticsNode.tree(): List<SemanticsNode> =
  listOf(this) + children.filter { it.layoutInfo.isPlaced }.flatMap { it.tree() }

/** Whether this is the root of a dialog or a menu, which has a window of its own. */
internal fun SemanticsNode.isOverlay(): Boolean =
  tree().any {
    SemanticsProperties.IsDialog in it.config || SemanticsProperties.IsPopup in it.config
  }

/** The window on top: the last opened dialog or menu, or the app itself. */
internal fun ComposeTestRule.topWindow(unmerged: Boolean = false): SemanticsNodeInteraction {
  val roots = onAllNodes(isRoot(), unmerged)
  return roots[roots.fetchSemanticsNodes().indexOfLast { it.isOverlay() }.coerceAtLeast(0)]
}

// A control fixed along the edge of a round screen is meant to be there. A row can move inwards.
private fun SemanticsNode.scrolls(): Boolean =
  generateSequence(this) { it.parent }
    .any { SemanticsProperties.VerticalScrollAxisRange in it.config }

/** Draws the window on top. Compose's own capture times out while a picture is loading. */
internal fun ComposeTestRule.drawTopWindow(): Bitmap {
  val view = (topWindow().fetchSemanticsNode().root as ViewRootForTest).view.rootView
  val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
  runOnUiThread {
    val canvas = Canvas(image)
    canvas.drawColor(Color.BLACK)
    view.draw(canvas)
  }
  return image
}

/**
 * Carries out one task the way a user would: it looks for a control by its spoken label, scrolls
 * until the control is on screen and taps it. It counts the taps and swipes and keeps a frame
 * before each one, marked with where the finger lands. [finish] saves the frames as a storyboard.
 *
 * [settle] waits for what Compose doesn't know about, such as pictures from a server.
 */
internal class Journey(
  private val rule: AndroidComposeTestRule<*, out ComponentActivity>,
  private val dir: File,
  private val settle: () -> Unit = rule::waitForIdle,
) {
  var taps = 0
    private set

  var swipes = 0
    private set

  private val frames = mutableListOf<Pair<Bitmap, String>>()

  /**
   * Returns the whole label, for a [label] that matches more than one control. [upFirst] is for a
   * list that opens on its current row, when the user knows that the target is above it.
   */
  fun tap(label: Regex, upFirst: Boolean = false): String = press(label, "tap", upFirst)

  fun hold(label: Regex): String = press(label, "hold")

  /** Taps the middle of the screen, for a surface that is one large target. */
  fun tapCenter() {
    rule.waitForIdle()
    val size = rule.topWindow().fetchSemanticsNode().size
    val center = Offset(size.width / 2f, size.height / 2f)
    record("${++taps}. tap the middle", center)
    rule.topWindow().performTouchInput { click(center) }
    rule.waitForIdle()
  }

  /** Swipes once across the screen, as from one photo to the next. */
  fun swipe(caption: String, from: Offset, to: Offset) {
    rule.waitForIdle()
    val size = rule.topWindow().fetchSemanticsNode().size
    val start = Offset(from.x * size.width, from.y * size.height)
    record(caption, start)
    swipes++
    rule.topWindow().performTouchInput {
      swipe(start, Offset(to.x * width, to.y * height), SWIPE_MILLIS)
    }
    rule.waitForIdle()
  }

  fun back() {
    record("swipe back", null)
    swipes++
    rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
    rule.waitForIdle()
  }

  /** Whether a control with this label is on the screen's tree, scrolled into view or not. */
  fun isShown(label: Regex): Boolean = find(label).isNotEmpty()

  /** Waits until some text or label matches, so the next frame doesn't show a loading state. */
  fun await(label: Regex) =
    rule.waitUntil("$label is on screen", AWAIT_MILLIS) {
      rule.topWindow().fetchSemanticsNode().tree().any {
        it.spokenLabel()?.let(label::containsMatchIn) == true
      }
    }

  /** Scrolls until the text can be read, not only until it is somewhere on the screen's tree. */
  fun read(text: Regex) {
    scrollUntil("text $text") { nodes ->
      nodes.filterIndexed { index, node ->
        val label = node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
        val at = node.boundsInRoot
        // Later nodes are drawn on top.
        val above = nodes.drop(index + 1).filter { SemanticsActions.OnClick in it.config }
        label?.let(text::containsMatchIn) == true && above.none { it.boundsInRoot.overlaps(at) }
      }
    }
  }

  private fun press(label: Regex, verb: String, upFirst: Boolean = false): String {
    val target = scrollUntil("control labelled $label", upFirst) { find(label) }
    val name = target.spokenLabel().orEmpty()
    val at = target.boundsInRoot.center
    record("${++taps}. $verb \"${name.take(28)}\"", at)
    rule.topWindow().performTouchInput { if (verb == "hold") longClick(at) else click(at) }
    rule.waitForIdle()
    return name
  }

  private fun find(label: Regex): List<SemanticsNode> =
    rule.topWindow().fetchSemanticsNode().tree().filter {
      SemanticsActions.OnClick in it.config && it.spokenLabel()?.let(label::containsMatchIn) == true
    }

  // Scrolls down, and back up once the end is reached, or the other way around. Something counts as
  // reachable once its middle is on screen and most of it is showing.
  private fun scrollUntil(
    what: String,
    upFirst: Boolean = false,
    find: (List<SemanticsNode>) -> List<SemanticsNode>,
  ): SemanticsNode {
    var down = !upFirst
    var before: List<Offset>? = null
    repeat(MAX_SWIPES) {
      rule.waitForIdle()
      val nodes = rule.topWindow().fetchSemanticsNode().tree()
      val height = nodes.first().size.height
      val middle = nodes.first().size.toSize().center
      // On a round screen the first and last rows are too narrow to hit.
      val edge = minOf(height * 0.08f, 24 * rule.density.density)
      val isRound = rule.activity.resources.configuration.isScreenRound
      find(nodes)
        .firstOrNull {
          val bounds = it.boundsInRoot
          !bounds.isEmpty &&
            bounds.height >= it.size.height * 0.7f &&
            bounds.center.y in edge..height - edge &&
            (!isRound || !it.scrolls() || (bounds.center - middle).getDistance() < middle.y - edge)
        }
        ?.let {
          return it
        }
      val positions = nodes.map { it.positionInRoot }
      if (positions == before) down = upFirst
      before = positions
      record(if (down) "swipe up" else "swipe down", null)
      swipes++
      // Low enough to be natural, and above a button at the bottom edge.
      val (from, to) = if (down) 0.65f to 0.2f else 0.2f to 0.65f
      rule.topWindow().performTouchInput {
        swipe(Offset(centerX, height * from), Offset(centerX, height * to), SWIPE_MILLIS)
      }
    }
    finish("stuck-${what.filter(Char::isLetter)}")
    error("no $what after $MAX_SWIPES swipes")
  }

  private fun record(caption: String, touch: Offset?) {
    settle()
    val app = rule.activity.window.decorView
    val top = (rule.topWindow().fetchSemanticsNode().root as ViewRootForTest).view.rootView
    val image = Bitmap.createBitmap(app.width, app.height, Bitmap.Config.ARGB_8888)
    rule.runOnUiThread {
      val canvas = Canvas(image)
      canvas.drawColor(Color.BLACK)
      if (top.width < app.width || top.height < app.height) app.draw(canvas)
      val at = IntArray(2).also(top::getLocationOnScreen)
      canvas.translate(at[0].toFloat(), at[1].toFloat())
      top.draw(canvas)
      if (touch != null) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.argb(150, 0, 230, 255)
        canvas.drawCircle(touch.x, touch.y, app.width * 0.05f, paint)
      }
    }
    frames += image to caption
  }

  fun finish(name: String) {
    record("done: $taps taps, $swipes swipes", null)
    val (width, height) = frames.first().first.let { it.width to it.height }
    val rowHeight = height + CAPTION_HEIGHT + GAP
    val rows = (frames.size + COLUMNS - 1) / COLUMNS
    val board =
      Bitmap.createBitmap(
        minOf(frames.size, COLUMNS) * (width + GAP) + GAP,
        rows * rowHeight + GAP,
        Bitmap.Config.ARGB_8888,
      )
    val canvas = Canvas(board)
    canvas.drawColor(Color.rgb(70, 70, 70))
    val text = Paint(Paint.ANTI_ALIAS_FLAG)
    text.color = Color.WHITE
    text.textSize = width / 18f
    text.typeface = Typeface.DEFAULT_BOLD
    frames.forEachIndexed { index, (image, caption) ->
      val x = (GAP + index % COLUMNS * (width + GAP)).toFloat()
      val y = (GAP + index / COLUMNS * rowHeight).toFloat()
      canvas.drawBitmap(image, x, y, null)
      canvas.drawText(caption, x, y + height + CAPTION_HEIGHT * 0.75f, text)
    }
    dir.mkdirs()
    File(dir, "$name.png").outputStream().use { board.compress(Bitmap.CompressFormat.PNG, 100, it) }
    File(dir, "costs.csv").appendText("$name,$taps,$swipes\n")
  }
}
