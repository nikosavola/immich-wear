package fi.nikosavola.immichwear.tile

import android.content.Context
import android.graphics.Bitmap
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import fi.nikosavola.immichwear.ui.MainActivity
import fi.nikosavola.immichwear.ui.navigation.ImmichRoutes
import java.nio.ByteBuffer

private const val OPEN_APP_CLICKABLE_ID = "open_immich"

internal const val MESSAGE_MAX_LINES = 6
private const val MESSAGE_SIDE_PADDING_DP = 24f

fun inlineImage(rgb565: ByteArray, sizePx: Int): ResourceBuilders.ImageResource =
  ResourceBuilders.ImageResource.Builder()
    .setInlineResource(
      ResourceBuilders.InlineImageResource.Builder()
        .setData(rgb565)
        .setWidthPx(sizePx)
        .setHeightPx(sizePx)
        .setFormat(ResourceBuilders.IMAGE_FORMAT_RGB_565)
        .build(),
    )
    .build()

fun toRgb565Bytes(bitmap: Bitmap): ByteArray {
  val rgb565 = bitmap.copy(Bitmap.Config.RGB_565, false)
  val buffer = ByteBuffer.allocate(rgb565.byteCount)
  rgb565.copyPixelsToBuffer(buffer)
  return buffer.array()
}

// The non-deprecated Image API binds the image to a ProtoLayoutScope instead of a resource id that
// onTileResourcesRequest registers, which is a different resource flow from the one used here.
@Suppress("DEPRECATION")
fun photoLayout(
  context: Context,
  resourceId: String,
  description: String,
): LayoutElementBuilders.LayoutElement =
  LayoutElementBuilders.Box.Builder()
    .setWidth(DimensionBuilders.expand())
    .setHeight(DimensionBuilders.expand())
    .setModifiers(
      ModifiersBuilders.Modifiers.Builder()
        .setClickable(openAppClickable(context))
        .setSemantics(
          ModifiersBuilders.Semantics.Builder().setContentDescription(description).build(),
        )
        .build(),
    )
    .addContent(
      LayoutElementBuilders.Image.Builder()
        .setResourceId(resourceId)
        .setWidth(DimensionBuilders.expand())
        .setHeight(DimensionBuilders.expand())
        .setContentScaleMode(LayoutElementBuilders.CONTENT_SCALE_MODE_CROP)
        .build(),
    )
    .build()

// startDestination, when non-null, opens straight to that NavHost route instead of Home - used to
// send the signed-out tile's tap directly to Settings rather than making the user tap through Home
// first.
fun messageLayout(
  context: Context,
  message: String,
  startDestination: String? = null,
): LayoutElementBuilders.LayoutElement =
  LayoutElementBuilders.Box.Builder()
    .setWidth(DimensionBuilders.expand())
    .setHeight(DimensionBuilders.expand())
    .setModifiers(
      ModifiersBuilders.Modifiers.Builder()
        .setClickable(openAppClickable(context, startDestination))
        .setPadding(
          ModifiersBuilders.Padding.Builder()
            .setStart(DimensionBuilders.dp(MESSAGE_SIDE_PADDING_DP))
            .setEnd(DimensionBuilders.dp(MESSAGE_SIDE_PADDING_DP))
            .build(),
        )
        .build(),
    )
    .addContent(
      LayoutElementBuilders.Text.Builder().setText(message).setMaxLines(MESSAGE_MAX_LINES).build(),
    )
    .build()

private fun openAppClickable(
  context: Context,
  startDestination: String? = null,
): ModifiersBuilders.Clickable {
  val activityBuilder =
    ActionBuilders.AndroidActivity.Builder()
      .setPackageName(context.packageName)
      .setClassName(MainActivity::class.java.name)
  if (startDestination != null) {
    activityBuilder.addKeyToExtraMapping(
      ImmichRoutes.EXTRA_START_DESTINATION,
      ActionBuilders.AndroidStringExtra.Builder().setValue(startDestination).build(),
    )
  }
  return ModifiersBuilders.Clickable.Builder()
    .setId(OPEN_APP_CLICKABLE_ID)
    .setOnClick(
      ActionBuilders.LaunchAction.Builder().setAndroidActivity(activityBuilder.build()).build(),
    )
    .build()
}
