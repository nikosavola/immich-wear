package fi.nikosavola.immichwear.data.api.dto

import kotlinx.serialization.Serializable

@Serializable
public data class MetadataSearchRequest(
  val size: Int,
  val order: String = "desc",
  // Null (all albums) for the timeline; a single-element list to scope to one album, since the
  // album-by-id endpoint does not return its assets inline in this server version.
  val albumIds: List<String>? = null,
  // Present so the timeline can move past whatever page the caller requests; absent (null) on the
  // very first page.
  val page: Int? = null,
  // Null (no filter) for the timeline and album grids; true to scope to the favorites view.
  val isFavorite: Boolean? = null,
  // An ISO 8601 date and time with its offset or Z. Null (no filter) starts at the newest photo.
  val takenBefore: String? = null,
  // Null finds all but the locked photos, so also archived ones and the videos of live photos.
  val visibility: String? = null,
)

/** The [MetadataSearchRequest.visibility] of what Immich shows on its own page of all photos. */
public const val VISIBILITY_TIMELINE: String = "timeline"

/** Out of the way, but still among the favorites and in albums. */
public const val VISIBILITY_ARCHIVE: String = "archive"

@Serializable public data class SearchMetadataResponse(val assets: SearchAssetResponse)

@Serializable
public data class SearchAssetResponse(
  val items: List<AssetDto>,
  // The server sends this as the next page *number* formatted as a string; null means this was
  // the last page. ImmichRepository parses it defensively (stops pagination rather than crashing
  // if a future server version changes this to a real opaque cursor).
  val nextPage: String? = null,
)
