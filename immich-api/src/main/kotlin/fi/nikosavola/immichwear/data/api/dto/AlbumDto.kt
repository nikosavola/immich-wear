package fi.nikosavola.immichwear.data.api.dto

import kotlinx.serialization.Serializable

@Serializable
public data class AlbumDto(
  val id: String,
  val albumName: String,
  val assetCount: Int,
  val albumThumbnailAssetId: String? = null,
  // Whether it has other people in it or a public link.
  val shared: Boolean = false,
  // Only from servers before version 3, and only for a single album.
  val assets: List<AssetDto> = emptyList(),
)
