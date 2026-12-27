package fi.nikosavola.immichwear.ui.detail

import android.content.Context
import android.text.format.DateUtils
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.data.api.dto.ExifInfoDto
import fi.nikosavola.immichwear.ui.breakable
import fi.nikosavola.immichwear.ui.unbreakable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Year
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME
import java.time.format.DateTimeParseException
import java.util.Formatter

/** What to list below the date and the place, most wanted first. */
internal fun photoFacts(asset: AssetDto): List<String> {
  val exif = asset.exifInfo ?: return listOf(breakable(asset.originalFileName))
  val size =
    listOfNotNull(formatDimensions(exif), exif.fileSizeInByte?.let(::formatFileSize))
      .joinToString(" · ")
      .ifBlank { null }
  return listOfNotNull(
    formatCamera(exif),
    // Only the aperture in it, which would break after its slash.
    exif.lensModel?.replace("f/", unbreakable("f/")),
    formatCameraSettings(exif),
    size,
    breakable(asset.originalFileName),
  )
}

private fun formatDimensions(exif: ExifInfoDto): String? {
  val width = exif.exifImageWidth
  val height = exif.exifImageHeight
  return if (width != null && height != null) unbreakable("$width × $height") else null
}

private fun formatCamera(exif: ExifInfoDto): String? =
  listOfNotNull(exif.make, exif.model).joinToString(" ").ifBlank { null }

private fun formatCameraSettings(exif: ExifInfoDto): String? {
  val parts =
    listOfNotNull(
      exif.fNumber?.let { "f/%.1f".format(it) },
      exif.exposureTime?.let { unbreakable("${it}s") },
      exif.iso?.let { unbreakable("ISO $it") },
      exif.focalLength?.let { "%.0fmm".format(it) },
    )
  return parts.joinToString(" · ").ifBlank { null }
}

internal fun formatLocation(exif: ExifInfoDto): String? =
  listOfNotNull(exif.city, exif.country).joinToString(", ").ifBlank { null }

private const val BYTES_PER_KB = 1024.0

private fun formatFileSize(bytes: Long): String {
  val kb = bytes / BYTES_PER_KB
  val mb = kb / BYTES_PER_KB
  return unbreakable(if (mb >= 1) "%.1f MB".format(mb) else "%.0f KB".format(kb))
}

private const val LOCAL_DATE_TIME_LENGTH = "2026-01-01T00:00:00".length

/**
 * When the photo was taken, the way the watch's language and 12 or 24 hour setting write it. The
 * year shows only for other years than this one, and then replaces the weekday.
 */
fun formatTakenAt(context: Context, localDateTime: String): String {
  val weekday = if (isThisYear(localDateTime)) DateUtils.FORMAT_SHOW_WEEKDAY else 0
  return format(context, localDateTime, weekday or DateUtils.FORMAT_SHOW_TIME)
}

/** Like [formatTakenAt], without the time. */
fun formatTakenOn(context: Context, localDateTime: String): String =
  format(context, localDateTime, flags = 0)

/** Writes a day like [formatTakenOn]. */
fun formatDay(context: Context, day: LocalDate): String =
  formatTakenOn(context, day.atStartOfDay().format(ISO_LOCAL_DATE_TIME))

private const val YEAR_DIGITS = 4

private fun isThisYear(localDateTime: String): Boolean =
  localDateTime.take(YEAR_DIGITS).toIntOrNull() == Year.now().value

// The server sends the photo's local time marked as UTC, so it is also shown as UTC. An unexpected
// string is shown as it is.
private fun format(context: Context, localDateTime: String, flags: Int): String {
  val millis =
    try {
      LocalDateTime.parse(localDateTime.take(LOCAL_DATE_TIME_LENGTH))
        .toInstant(ZoneOffset.UTC)
        .toEpochMilli()
    } catch (_: DateTimeParseException) {
      return localDateTime
    }
  val year = if (isThisYear(localDateTime)) DateUtils.FORMAT_NO_YEAR else DateUtils.FORMAT_SHOW_YEAR
  val allFlags = flags or year or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL
  return DateUtils.formatDateRange(context, Formatter(), millis, millis, allFlags, "UTC").toString()
}
