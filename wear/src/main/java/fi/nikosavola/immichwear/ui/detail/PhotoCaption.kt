package fi.nikosavola.immichwear.ui.detail

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.IconToggleButton
import androidx.wear.compose.material3.IconToggleButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.data.api.dto.AssetTypeEnum
import kotlinx.coroutines.delay

private const val SHOWN_MILLIS = 4_000L
private const val SCRIM_ALPHA = 0.85f
private const val SCRIM_TEXT_TOP = 0.25f
private const val SCRIM_TEXT_ALPHA = 0.55f

/** Whether the date and the buttons lie over the photo. They leave by themselves. */
@Stable
class PhotoCaptionState {
  var isVisible by mutableStateOf(true)
    private set

  // Each touch starts the countdown again.
  internal var touches by mutableIntStateOf(0)
    private set

  fun show() {
    isVisible = true
    touches++
  }

  fun hide() {
    isVisible = false
  }

  fun toggle() = if (isVisible) hide() else show()
}

@Composable
fun rememberPhotoCaptionState(): PhotoCaptionState {
  val state = remember { PhotoCaptionState() }
  // Longer for people who asked Android for more time, such as screen reader users.
  val shownMillis =
    LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(
      SHOWN_MILLIS,
      containsIcons = true,
      containsText = true,
      containsControls = true,
    ) ?: SHOWN_MILLIS
  val screenReader = LocalContext.current.getSystemService(AccessibilityManager::class.java)
  LaunchedEffect(state.touches, state.isVisible, shownMillis) {
    if (state.isVisible) {
      delay(shownMillis)
      // The recommended time ignores TalkBack, which reads the caption before it reaches the
      // buttons.
      if (!screenReader.isTouchExplorationEnabled) state.hide()
    }
  }
  return state
}

/** What a screen reader calls the photo. */
internal fun photoName(context: Context, asset: AssetDto): String {
  val name = if (asset.type == AssetTypeEnum.VIDEO) R.string.video_name else R.string.photo_name
  val taken = formatTakenAt(context, asset.localDateTime)
  val place = asset.exifInfo?.let(::formatLocation)
  return context.getString(name, listOfNotNull(taken, place).joinToString(", "))
}

@Composable
internal fun favoriteLabel(asset: AssetDto): String =
  stringResource(
    if (asset.isFavorite) R.string.photo_remove_favorite else R.string.photo_add_favorite,
  )

@Composable
internal fun FavoriteIcon(asset: AssetDto, contentDescription: String?) {
  Icon(
    painter =
      painterResource(
        if (asset.isFavorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border,
      ),
    contentDescription = contentDescription,
  )
}

/** When and where the photo was taken, with buttons for the favorite and the details. */
@Composable
internal fun PhotoCaption(
  asset: AssetDto,
  isTogglingFavorite: Boolean,
  isVisible: Boolean,
  onToggleFavorite: () -> Unit,
  onShowDetails: () -> Unit,
  modifier: Modifier = Modifier,
  showsPlace: Boolean = true,
) {
  AnimatedVisibility(visible = isVisible, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .background(
            Brush.verticalGradient(
              0f to Color.Transparent,
              SCRIM_TEXT_TOP to Color.Black.copy(SCRIM_TEXT_ALPHA),
              1f to Color.Black.copy(SCRIM_ALPHA),
            ),
          )
          .padding(top = 24.dp, bottom = 10.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      CaptionDate(formatTakenAt(LocalContext.current, asset.localDateTime))
      if (asset.type == AssetTypeEnum.VIDEO) {
        CaptionText(stringResource(R.string.asset_detail_video_unsupported))
      } else if (showsPlace) {
        asset.exifInfo?.let(::formatLocation)?.let { CaptionText(it) }
      }
      Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 6.dp),
      ) {
        FavoriteButton(asset, isTogglingFavorite, onToggleFavorite)
        FilledTonalIconButton(
          onClick = onShowDetails,
          shapes = IconButtonDefaults.animatedShapes(),
        ) {
          Icon(
            painter = painterResource(R.drawable.ic_info),
            contentDescription = stringResource(R.string.photo_details),
          )
        }
      }
    }
  }
}

// Round while it is no favorite, and squarer and filled once it is one.
@Composable
private fun FavoriteButton(asset: AssetDto, isToggling: Boolean, onToggle: () -> Unit) {
  val haptics = LocalHapticFeedback.current
  val label = favoriteLabel(asset)
  IconToggleButton(
    checked = asset.isFavorite,
    onCheckedChange = { isFavorite ->
      haptics.performHapticFeedback(
        if (isFavorite) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff,
      )
      onToggle()
    },
    enabled = !isToggling,
    shapes = IconToggleButtonDefaults.variantAnimatedShapes(),
    // The label says what a tap does, which the state of a switch would contradict.
    modifier =
      Modifier.clearAndSetSemantics {
        contentDescription = label
        role = Role.Button
        if (isToggling) disabled()
        onClick {
          onToggle()
          true
        }
      },
  ) {
    FavoriteIcon(asset, contentDescription = null)
  }
}

@Composable
private fun CaptionText(text: String) {
  Text(
    text = text,
    color = Color.White,
    style = MaterialTheme.typography.bodyMedium,
    textAlign = TextAlign.Center,
    maxLines = 2,
    overflow = TextOverflow.Ellipsis,
    modifier = Modifier.padding(horizontal = 16.dp),
  )
}

// One line at any text size, so the time is never the part that is left out.
@Composable
private fun CaptionDate(text: String) {
  val style = MaterialTheme.typography.bodyMedium
  BasicText(
    text = text,
    style = style.copy(color = Color.White),
    maxLines = 1,
    autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = style.fontSize),
    modifier = Modifier.padding(horizontal = 16.dp),
  )
}
