package fi.nikosavola.immichwear.ui.detail

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.material3.Text
import fi.nikosavola.immichwear.data.api.dto.ExifInfoDto
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.Year
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Formatter

@Composable
fun ExifDetails(exif: ExifInfoDto) {
  formatDimensions(exif)?.let { Text(text = it, textAlign = TextAlign.Center) }
  formatCamera(exif)?.let { Text(text = it, textAlign = TextAlign.Center) }
  exif.lensModel?.let { Text(text = it, textAlign = TextAlign.Center) }
  formatCameraSettings(exif)?.let { Text(text = it, textAlign = TextAlign.Center) }
  formatLocation(exif)?.let { Text(text = it, textAlign = TextAlign.Center) }
  exif.fileSizeInByte?.let { Text(text = formatFileSize(it), textAlign = TextAlign.Center) }
}

private fun formatDimensions(exif: ExifInfoDto): String? {
  val width = exif.exifImageWidth
  val height = exif.exifImageHeight
  return if (width != null && height != null) "$width × $height" else null
}

private fun formatCamera(exif: ExifInfoDto): String? =
  listOfNotNull(exif.make, exif.model).joinToString(" ").ifBlank { null }

private fun formatCameraSettings(exif: ExifInfoDto): String? {
  val parts =
    listOfNotNull(
      exif.fNumber?.let { "f/%.1f".format(it) },
      exif.exposureTime?.let { "${it}s" },
      exif.iso?.let { "ISO $it" },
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
  return if (mb >= 1) "%.1f MB".format(mb) else "%.0f KB".format(kb)
}

private val DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm")

// A malformed/unexpected date string is a plain server-response boundary condition, not a bug -
// falling back to the raw string is the correct, deliberate behavior here.
@Suppress("SwallowedException")
fun formatLocalDateTime(raw: String): String =
  try {
    OffsetDateTime.parse(raw).format(DATE_TIME_FORMATTER)
  } catch (e: DateTimeParseException) {
    raw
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
