package fi.nikosavola.immichwear.data

import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.data.api.immichJson
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString

/** The lists that outlive the connection, each in a file of its name. */
enum class CachedList {
  TIMELINE,
  FAVORITES,
  MEMORIES,
}

/**
 * Best-effort disk cache for the most recent page of a paginated asset feed (timeline, favorites),
 * so the grid isn't empty on a cold start with no connectivity - see [ImmichRepository]. Every
 * operation swallows its own I/O/serialization failures: a corrupt or missing cache should fall
 * back to "nothing cached", never crash or surface as a user-facing error.
 */
interface AssetCache {
  suspend fun save(list: CachedList, items: List<AssetDto>)

  /** Null if nothing is cached for [list], or the cached data can't be read back. */
  suspend fun load(list: CachedList): List<AssetDto>?

  /**
   * Removes only [list], unlike [clear]. Used when a live fetch authoritatively reports an empty
   * feed, so a stale non-empty entry from before the user deleted/unfavorited everything can't
   * outlive that answer and resurface later while offline.
   */
  suspend fun remove(list: CachedList)

  /**
   * Called on sign-out and on connecting to a (possibly different) server - see
   * [ImmichRepository] - so one account's cached photos never surface under another.
   */
  suspend fun clear()
}

/** Stores the lists as JSON in [cacheDir], which must not hold anything else. */
class FileAssetCache(private val cacheDir: File) : AssetCache {
  override suspend fun save(list: CachedList, items: List<AssetDto>): Unit =
    withContext(Dispatchers.IO) {
      try {
        val bytes = immichJson.encodeToString(items).toByteArray()
        val file = file(list)
        // Every first-page fetch re-saves, usually unchanged: skip the flash write then.
        if (!file.isFile || !file.readBytes().contentEquals(bytes)) replace(file, bytes)
      } catch (e: IOException) {
        // Best-effort: a failed save just means the next offline fallback has nothing to load.
      }
    }

  // In one step, so that a reader never gets half of a file, also after the process died.
  private fun replace(file: File, bytes: ByteArray) {
    cacheDir.mkdirs()
    val temp = File.createTempFile(file.name, null, cacheDir)
    temp.writeBytes(bytes)
    val _ = Files.move(temp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
  }

  override suspend fun load(list: CachedList): List<AssetDto>? =
    withContext(Dispatchers.IO) {
      try {
        immichJson.decodeFromString<List<AssetDto>>(file(list).readText())
      } catch (e: IOException) {
        null
      } catch (e: SerializationException) {
        null
      }
    }

  override suspend fun remove(list: CachedList): Unit =
    withContext(Dispatchers.IO) { file(list).delete() }

  override suspend fun clear(): Unit = withContext(Dispatchers.IO) { cacheDir.deleteRecursively() }

  private fun file(list: CachedList) = File(cacheDir, "${list.name.lowercase()}.json")
}
