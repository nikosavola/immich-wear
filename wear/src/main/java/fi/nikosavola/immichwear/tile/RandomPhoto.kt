package fi.nikosavola.immichwear.tile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import coil3.BitmapImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import fi.nikosavola.immichwear.data.ImmichRepository
import fi.nikosavola.immichwear.data.ImmichResult
import fi.nikosavola.immichwear.data.TimelinePage
import fi.nikosavola.immichwear.data.api.AssetThumbnailSize
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.data.api.dto.VISIBILITY_ARCHIVE
import fi.nikosavola.immichwear.data.api.thumbnailUrl
import fi.nikosavola.immichwear.di.AppContainer
import fi.nikosavola.immichwear.ui.navigation.ImmichRoutes

/**
 * A random favorite that isn't archived, or a random recent photo without any. Null for an empty
 * library.
 */
internal suspend fun ImmichRepository.randomPhoto(): ImmichResult<AssetDto?> =
  randomOf(favorites()).let { favorite ->
    if (favorite == ImmichResult.Success(null)) randomOf(timeline()) else favorite
  }

private fun randomOf(photos: ImmichResult<TimelinePage>): ImmichResult<AssetDto?> =
  when (photos) {
    is ImmichResult.Success ->
      ImmichResult.Success(
        photos.value.items.filter { it.visibility != VISIBILITY_ARCHIVE }.randomOrNull(),
      )
    is ImmichResult.Failure -> photos
  }

/** Opens the photo in the list that [randomPhoto] took it from. */
internal fun routeOf(photo: AssetDto): String =
  if (photo.isFavorite) {
    ImmichRoutes.assetDetailFromFavorites(photo.id)
  } else {
    ImmichRoutes.assetDetailFromTimeline(photo.id)
  }

/** The middle of the photo as a square of [sizePx], or null when it can't be loaded. */
internal suspend fun AppContainer.loadSquare(
  context: Context,
  assetId: String,
  thumbnailSize: AssetThumbnailSize,
  sizePx: Int,
): Bitmap? {
  val request =
    ImageRequest.Builder(context)
      .data(thumbnailUrl(assetId, thumbnailSize))
      .size(sizePx)
      .scale(Scale.FILL)
      .precision(Precision.INEXACT)
      // The picture leaves the process, or is read here.
      .allowHardware(false)
      .build()
  val image = (imageLoader.execute(request) as? SuccessResult)?.image as? BitmapImage
  return image?.let { centerCropSquareScaled(it.bitmap, sizePx) }
}

// Crop and scale in one pass so no unscaled intermediate crop is allocated.
internal fun centerCropSquareScaled(bitmap: Bitmap, sizePx: Int): Bitmap {
  val side = minOf(bitmap.width, bitmap.height)
  val x = (bitmap.width - side) / 2
  val y = (bitmap.height - side) / 2
  val scale = sizePx.toFloat() / side
  val matrix = Matrix().apply { setScale(scale, scale) }
  return Bitmap.createBitmap(bitmap, x, y, side, side, matrix, true)
}
