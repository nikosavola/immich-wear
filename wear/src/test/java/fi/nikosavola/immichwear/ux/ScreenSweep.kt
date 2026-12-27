package fi.nikosavola.immichwear.ux

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextLayoutResult
import java.io.File
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val MAX_SWIPES = 60

// Rows outside the middle half may be on their way off the screen while a list is scrolled.
private const val EDGE_BAND = 0.25f

// Height of a capital letter as a share of the font size.
private const val CAP_HEIGHT = 0.72f

// Wear's scaffold brings its clock back two seconds after the last scroll, over whatever is there.
private const val CLOCK_RETURNS_MILLIS = 3_000L
private const val CLOCK_TAG = "time_text"
private const val CLOCK_WIDTH_DP = 40f
private const val CLOCK_BOTTOM_DP = 19f

/**
 * Scrolls a screen from top to bottom and collects [problems] at each stop: text too close to the
 * edge, cut text, words broken in the middle, controls that are too small or have no spoken label,
 * elements that hide others from a screen reader, controls that are read out twice, and text under
 * the clock of a round watch. Each stop is saved to [dir], to look at.
 */
internal class ScreenSweep(
  private val rule: ComposeTestRule,
  private val dir: File,
  private val round: Boolean,
  private val safeMarginDp: Float = if (round) 6f else 12f,
  private val minTargetDp: Float = 48f,
  private val mayBeCut: Regex? = null,
  // Text that scrolls past by itself, such as a long title in a player.
  private val mayMove: Regex? = null,
  // Labels of pinned headers and bars that content scrolls under.
  private val mayCover: Regex? = null,
  // Where to swipe, as a share of the width. A window with two panes needs one for each.
  private val swipeAt: List<Float> = listOf(0.5f),
  // Waits for what Compose doesn't know about, such as pictures from a server.
  private val settle: () -> Unit = rule::waitForIdle,
) {
  val problems = sortedSetOf<String>()

  /**
   * Stops after [maxSwipes], for a screen where only the top matters. A list that opens on its
   * current row, and not at its top, sets [opensAtTop] to false.
   */
  fun walk(screen: String, maxSwipes: Int = MAX_SWIPES, opensAtTop: Boolean = true) {
    var previous: List<Offset>? = null
    for (step in 0..maxSwipes) {
      settle()
      if (round && step > 0) rule.mainClock.advanceTimeBy(CLOCK_RETURNS_MILLIS)
      val positions = textNodes().map { it.positionInRoot }
      val atEnd = positions == previous
      check(screen, atTop = opensAtTop && step == 0, atEnd = atEnd)
      if (atEnd) return
      save(rule.drawTopWindow(), "$screen-%02d".format(step))
      previous = positions
      for (x in swipeAt) {
        rule.topWindow().performTouchInput {
          swipe(Offset(width * x, height * 0.6f), Offset(width * x, height * 0.35f), 400)
        }
        rule.waitForIdle()
      }
    }
    if (maxSwipes == MAX_SWIPES) problems += "$screen: still scrolling after $maxSwipes swipes"
  }

  private fun nodes(unmerged: Boolean = false) =
    rule.topWindow(unmerged).fetchSemanticsNode().tree()

  private fun textNodes() =
    nodes(unmerged = true).filter { SemanticsActions.GetTextLayoutResult in it.config }

  private fun check(screen: String, atTop: Boolean, atEnd: Boolean) {
    val clockShows =
      nodes(unmerged = true).any { it.config.getOrNull(SemanticsProperties.TestTag) == CLOCK_TAG }
    for (node in textNodes()) {
      val layouts = mutableListOf<TextLayoutResult>()
      val _ = node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
      val layout = layouts.singleOrNull()
      if (layout != null && mayMove?.containsMatchIn(layout.layoutInput.text.text) != true) {
        checkMargins(screen, node, layout, atTop, atEnd)
        checkWholeText(screen, layout)
      }
      if (layout != null && clockShows) checkUnderClock(screen, node, layout)
    }
    val nodes = nodes()
    nodes.filter { it.isControl() && !it.boundsInRoot.isEmpty }.forEach { checkControl(screen, it) }
    checkCovered(screen, nodes)
    nodes(unmerged = true).forEach { checkSpokenOnce(screen, it) }
  }

  private fun checkMargins(
    screen: String,
    node: SemanticsNode,
    layout: TextLayoutResult,
    atTop: Boolean,
    atEnd: Boolean,
  ) {
    val coordinates = node.layoutInfo.coordinates
    val window = coordinates.findRootCoordinates().size
    val density = layout.layoutInput.density
    val capHeight = with(density) { layout.layoutInput.style.fontSize.toPx() } * CAP_HEIGHT
    val band =
      (if (atTop) 0f else EDGE_BAND) * window.height..(1 - if (atEnd) 0f else EDGE_BAND) *
          window.height

    repeat(layout.lineCount) { line ->
      val baseline = layout.getLineBaseline(line)
      val corners =
        listOf(layout.getLineLeft(line), layout.getLineRight(line)).flatMap { x ->
          listOf(baseline - capHeight, baseline).map { coordinates.localToRoot(Offset(x, it)) }
        }
      val clearance =
        if (round) {
          val radius = window.width / 2f
          radius - corners.maxOf { hypot(it.x - radius, it.y - radius) }
        } else {
          corners.minOf { minOf(it.x, window.width - it.x) }
        }
      if (corners.all { it.y in band } && clearance < safeMarginDp * density.density) {
        val shown = layout.textOf(line)
        val dp = (clearance / density.density).roundToInt()
        if (shown.isNotEmpty()) problems += "$screen: \"$shown\" is ${dp}dp from the edge"
      }
    }
  }

  private fun checkUnderClock(screen: String, node: SemanticsNode, layout: TextLayoutResult) {
    val coordinates = node.layoutInfo.coordinates
    val density = layout.layoutInput.density
    val middle = coordinates.findRootCoordinates().size.width / 2f
    val reach = CLOCK_WIDTH_DP / 2 * density.density * density.fontScale
    val bottom = CLOCK_BOTTOM_DP * density.density * density.fontScale
    val capHeight = with(density) { layout.layoutInput.style.fontSize.toPx() } * CAP_HEIGHT
    repeat(layout.lineCount) { line ->
      val baseline = layout.getLineBaseline(line)
      val start = coordinates.localToRoot(Offset(layout.getLineLeft(line), baseline - capHeight))
      val end = coordinates.localToRoot(Offset(layout.getLineRight(line), baseline))
      val covered =
        start.y < bottom && end.y > 0 && start.x < middle + reach && end.x > middle - reach
      if (covered) problems += """$screen: the clock covers "${layout.textOf(line)}""""
    }
  }

  private fun TextLayoutResult.textOf(line: Int) =
    layoutInput.text.text.substring(getLineStart(line), getLineEnd(line)).trim()

  private fun checkWholeText(screen: String, layout: TextLayoutResult) {
    val text = layout.layoutInput.text.text
    if (mayBeCut?.containsMatchIn(text) == true) return
    // hasVisualOverflow is also true for text that is shown in full.
    if (layout.didOverflowHeight || (0 until layout.lineCount).any(layout::isLineEllipsized)) {
      problems += "$screen: \"$text\" is cut"
    }
    for (line in 0 until layout.lineCount - 1) {
      val end = layout.getLineEnd(line)
      if (end in 1 until text.length && text[end - 1].isLatin() && text[end].isLatin()) {
        problems += "$screen: \"$text\" breaks inside a word"
      }
    }
  }

  // Scripts such as Japanese may break anywhere.
  private fun Char.isLatin() = isLetter() && code < 0x250

  private fun SemanticsNode.isControl() =
    SemanticsActions.OnClick in config ||
      SemanticsActions.SetProgress in config ||
      SemanticsProperties.ToggleableState in config

  private fun checkControl(screen: String, node: SemanticsNode) {
    val label = node.spokenLabel()
    val density = node.layoutInfo.density.density
    // A symbol such as a heart is not a name.
    val nameless = label == null || label.none(Char::isLetterOrDigit)
    // Material's dialog buttons keep the name on a second control inside.
    if (nameless && node.children.all { !it.isControl() || it.spokenLabel() == null }) {
      val at = node.boundsInRoot
      problems +=
        "$screen: a control has no spoken label, at ${(at.left / density).roundToInt()}," +
          "${(at.top / density).roundToInt()}dp, ${(at.width / density).roundToInt()}x" +
          "${(at.height / density).roundToInt()}dp"
    }
    // Dragged, not tapped: Material's own slider is 44dp tall.
    if (SemanticsActions.SetProgress in node.config) return
    val size = node.touchBoundsInRoot
    // A row leaving the screen is clipped, so only whole ones are measured.
    val bounds = node.layoutInfo.coordinates.boundsInRoot()
    val whole = bounds.height >= node.size.height - 1 && bounds.top > 0
    if (whole && minOf(size.width, size.height) / density < minTargetDp - 1) {
      problems +=
        "$screen: \"$label\" is ${(size.width / density).roundToInt()}x" +
          "${(size.height / density).roundToInt()}dp"
    }
  }

  // A description on a card or button doesn't replace the text inside, TalkBack reads both.
  private fun checkSpokenOnce(screen: String, node: SemanticsNode) {
    val config = node.config
    val description = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
    if (
      description == null || !config.isMergingSemanticsOfDescendants || config.isClearingSemantics
    ) {
      return
    }
    val inside = node.spokenInside()
    if (inside.isNotEmpty()) {
      problems += """$screen: "$description" is followed by "${inside.joinToString()}""""
    }
  }

  private fun SemanticsNode.spokenInside(): List<String> =
    children
      .filter { !it.config.isMergingSemanticsOfDescendants }
      .flatMap { child ->
        listOfNotNull(child.spokenLabel()?.ifBlank { null }) +
          if (child.config.isClearingSemantics) emptyList() else child.spokenInside()
      }

  // Android hides an element from screen readers when a later one with a label covers it.
  private fun checkCovered(screen: String, nodes: List<SemanticsNode>) {
    val labelled = nodes.filter { it.spokenLabel() != null && !it.boundsInRoot.isEmpty }
    labelled.forEachIndexed { index, node ->
      val own = node.tree().map { it.id }
      labelled
        .drop(index + 1)
        .filter { it.id !in own && it.boundsInRoot.covers(node.boundsInRoot) }
        .filter { mayCover?.containsMatchIn(it.spokenLabel().orEmpty()) != true }
        .forEach { problems += """$screen: "${it.spokenLabel()}" hides "${node.spokenLabel()}"""" }
    }
  }

  private fun Rect.covers(other: Rect) =
    left <= other.left && top <= other.top && right >= other.right && bottom >= other.bottom

  private fun save(image: Bitmap, name: String) {
    dir.mkdirs()
    File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
  }
}
