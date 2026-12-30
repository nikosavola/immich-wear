package fi.nikosavola.immichwear.data

import fi.nikosavola.immichwear.data.api.ImmichApi
import fi.nikosavola.immichwear.data.api.dto.AlbumDto
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

private const val FIRST_WITH_SHARED_ALBUMS = 3

/**
 * Albums with the photos of others. Servers before version 3 don't list the albums that others
 * shared, and their search only finds one's own photos.
 */
internal class SharedAlbums(private val api: ImmichApi) {
  suspend fun list(): List<AlbumDto> = coroutineScope {
    val asksForShared = async { isOldServer() }
    val albums = api.getAlbums()
    if (asksForShared.await()) {
      (albums + api.getAlbums(shared = true)).distinctBy { it.id }
    } else {
      albums
    }
  }

  /**
   * The first photos in the album, by [search]. An old server doesn't find those of others or
   * archived ones. When some are missing, the album comes in one piece, which has them all.
   */
  suspend fun firstPhotos(
    albumId: String,
    search: suspend () -> ImmichResult<TimelinePage>,
  ): ImmichResult<TimelinePage> = coroutineScope {
    val mayLackPhotos = async { isOldServer() }
    val found = search()
    if (found is ImmichResult.Success && mayLackPhotos.await()) {
      runCatchingImmich {
        val album = api.getAlbum(albumId, withoutAssets = true)
        val foundAll = found.value.nextPage != null || album.assetCount == found.value.items.size
        if (album.shared || !foundAll) {
          val photos = api.getAlbum(albumId).assets
          TimelinePage(photos.sortedByDescending { it.localDateTime }, nextPage = null)
        } else {
          found.value
        }
      }
    } else {
      mayLackPhotos.cancel()
      found
    }
  }

  private suspend fun isOldServer(): Boolean {
    val version = runCatchingImmich { api.getServerVersion() }
    return version is ImmichResult.Success && version.value.major < FIRST_WITH_SHARED_ALBUMS
  }
}
