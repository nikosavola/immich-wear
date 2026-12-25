package fi.nikosavola.immichwear.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.ui.detail.formatTakenAt

/** A day of its own for each id that ends in a number, so photos can be told apart by name. */
internal fun dateOf(id: String): String =
  "2026-01-%02dT00:00:00Z".format(id.filter(Char::isDigit).ifEmpty { "31" }.toInt())

/** What a screen reader calls the photo with this id. */
internal fun nameOf(id: String): String {
  val context = ApplicationProvider.getApplicationContext<Context>()
  return context.getString(R.string.photo_name, formatTakenAt(context, dateOf(id)))
}
