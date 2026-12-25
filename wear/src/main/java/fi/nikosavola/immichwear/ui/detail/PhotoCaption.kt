package fi.nikosavola.immichwear.ui.detail

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.data.api.dto.AssetTypeEnum

/** What a screen reader calls the photo. */
@Composable
internal fun photoName(asset: AssetDto): String {
  val name = if (asset.type == AssetTypeEnum.VIDEO) R.string.video_name else R.string.photo_name
  val taken = formatTakenAt(LocalContext.current, asset.localDateTime)
  val place = asset.exifInfo?.let(::formatLocation)
  return stringResource(name, listOfNotNull(taken, place).joinToString(", "))
}
