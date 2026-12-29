package fi.nikosavola.immichwear.ui.navigation

import android.net.Uri
import java.time.LocalDate

/**
 * Route names as constants (not scattered string literals) so new destinations extend this cleanly.
 */
object ImmichRoutes {
  const val HOME = "home"
  const val SETTINGS = "settings"

  // The intent extra that says where a tap on the tile leads. See TileLayouts.kt.
  const val EXTRA_START_DESTINATION = "start_destination"
  const val TIMELINE = "timeline"
  const val TIMELINE_PATTERN = "$TIMELINE?until={until}"
  const val PICK_DAY_PATTERN = "pickDay?shown={shown}"
  const val FAVORITES = "favorites"
  const val ALBUMS = "albums"
  const val ALBUM_DETAIL_PATTERN = "albumDetail/{albumId}?name={albumName}"

  // `source` tells AssetDetailDestination which paginated list to re-query for the sibling assets
  // used by next/previous paging - "timeline", "until:<day>", "favorites", "memory",
  // "search:<description>" (see SearchRoutes), or "album:<albumId>" for a specific album's grid.
  // See fetchPageFor in NavGraph.kt.
  const val ASSET_DETAIL_PATTERN = "assetDetail/{source}/{assetId}"
  const val SOURCE_TIMELINE = "timeline"
  const val SOURCE_FAVORITES = "favorites"
  const val SOURCE_MEMORY = "memory"
  private const val SOURCE_ALBUM_PREFIX = "album:"
  private const val SOURCE_UNTIL_PREFIX = "until:"
  private val TILE_PHOTO = Regex("assetDetail/($SOURCE_FAVORITES|$SOURCE_TIMELINE)/[A-Za-z0-9-]+")

  /** The photos taken on [day] or before it. */
  fun timelineUntil(day: LocalDate) = "$TIMELINE?until=$day"

  /** Asks for a day, starting at the one that the list [shown] now begins with. */
  fun pickDay(shown: LocalDate?) = if (shown == null) "pickDay" else "pickDay?shown=$shown"

  fun assetDetailFromTimeline(assetId: String, until: LocalDate? = null) =
    assetDetail(if (until == null) SOURCE_TIMELINE else "$SOURCE_UNTIL_PREFIX$until", assetId)

  fun assetDetailFromFavorites(assetId: String) = assetDetail(SOURCE_FAVORITES, assetId)

  fun assetDetailFromMemory(assetId: String) = assetDetail(SOURCE_MEMORY, assetId)

  fun assetDetailFromAlbum(albumId: String, assetId: String) =
    assetDetail("$SOURCE_ALBUM_PREFIX$albumId", assetId)

  /**
   * Null unless [source] was built by [assetDetailFromAlbum], in which case this is its albumId.
   */
  fun albumIdFromSource(source: String): String? =
    source.takeIf { it.startsWith(SOURCE_ALBUM_PREFIX) }?.removePrefix(SOURCE_ALBUM_PREFIX)

  /** Null unless [source] is a timeline that begins at a day, in which case this is that day. */
  fun untilFromSource(source: String): LocalDate? =
    source
      .takeIf { it.startsWith(SOURCE_UNTIL_PREFIX) }
      ?.let { LocalDate.parse(it.removePrefix(SOURCE_UNTIL_PREFIX)) }

  fun albumDetail(albumId: String, name: String) = "albumDetail/$albumId?name=${Uri.encode(name)}"

  /**
   * The route in [extra], or null for one that the tile doesn't send, as any app can start this.
   */
  fun fromTile(extra: String?): String? = extra?.takeIf { it == SETTINGS || TILE_PHOTO.matches(it) }

  internal fun assetDetail(source: String, assetId: String) = "assetDetail/$source/$assetId"
}
