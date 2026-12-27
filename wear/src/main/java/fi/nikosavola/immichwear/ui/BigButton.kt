package fi.nikosavola.immichwear.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.ButtonGroup
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButton
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text

/** An icon above a word. [name] is what a screen reader says, where [label] is a shorter form. */
class BigButton(
  @param:DrawableRes val icon: Int,
  @param:StringRes val label: Int,
  @param:StringRes val name: Int = label,
  val onClick: () -> Unit,
)

/** Big buttons side by side, to hit without looking for long. The pressed one takes more room. */
@Composable
fun BigButtonRow(
  buttons: List<BigButton>,
  transformation: SurfaceTransformation,
  modifier: Modifier = Modifier,
) {
  val style = MaterialTheme.typography.labelSmall
  val height = 44.dp + with(LocalDensity.current) { style.lineHeight.toDp() }
  // The list has room on the sides already.
  ButtonGroup(modifier, contentPadding = PaddingValues(0.dp), transformation = transformation) {
    for (button in buttons) {
      val interactions = remember { MutableInteractionSource() }
      val name = stringResource(button.name)
      IconButton(
        onClick = button.onClick,
        colors = IconButtonDefaults.filledTonalIconButtonColors(),
        shapes = IconButtonDefaults.animatedShapes(),
        interactionSource = interactions,
        modifier =
          Modifier.weight(1f).animateWidth(interactions).height(height).semantics {
            contentDescription = name
          },
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          // The rounded ends narrow the lower half, where the word is.
          modifier =
            Modifier.clearAndSetSemantics {}.padding(start = 6.dp, end = 6.dp, bottom = 4.dp),
        ) {
          Icon(painterResource(button.icon), contentDescription = null, Modifier.size(24.dp))
          WordThatFits(stringResource(button.label), style)
        }
      }
    }
  }
}

// On one line, at 12sp if it has to, or not at all. The icon stands for it then.
@Composable
private fun WordThatFits(word: String, style: TextStyle) {
  val measurer = rememberTextMeasurer()
  BoxWithConstraints {
    listOf(style, style.copy(fontSize = 12.sp))
      .firstOrNull { measurer.measure(word, it, maxLines = 1).size.width <= constraints.maxWidth }
      ?.let { Text(word, style = it, maxLines = 1) }
  }
}
