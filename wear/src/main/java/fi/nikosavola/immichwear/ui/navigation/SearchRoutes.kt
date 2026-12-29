package fi.nikosavola.immichwear.ui.navigation

import android.net.Uri

/** The search's part of [ImmichRoutes]. */
internal object SearchRoutes {
  const val PATTERN = "search?description={description}"
  private const val SOURCE_PREFIX = "search:"

  fun results(description: String) = "search?description=${Uri.encode(description)}"

  fun assetDetail(description: String, assetId: String) =
    ImmichRoutes.assetDetail(SOURCE_PREFIX + Uri.encode(description), assetId)

  /** Null unless [source], as decoded by the navigation, is a search. */
  fun descriptionFromSource(source: String): String? =
    source.takeIf { it.startsWith(SOURCE_PREFIX) }?.removePrefix(SOURCE_PREFIX)
}
