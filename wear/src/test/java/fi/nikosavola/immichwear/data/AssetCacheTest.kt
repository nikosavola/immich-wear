package fi.nikosavola.immichwear.data

import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.data.api.dto.AssetTypeEnum
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private fun asset(id: String) =
  AssetDto(
    id = id,
    type = AssetTypeEnum.IMAGE,
    originalFileName = "$id.jpg",
    localDateTime = "2026-01-01T00:00:00Z",
  )

class AssetCacheTest {
  @get:Rule val tempFolder = TemporaryFolder()

  private fun cache() = FileAssetCache(tempFolder.newFolder())

  @Test
  fun `load returns null when nothing was ever saved`() = runTest {
    assertNull(cache().load(CachedList.TIMELINE))
  }

  @Test
  fun `save then load round-trips the items`() = runTest {
    val cache = cache()
    val items = listOf(asset("a1"), asset("a2"))

    cache.save(CachedList.TIMELINE, items)

    assertEquals(items, cache.load(CachedList.TIMELINE))
  }

  @Test
  fun `saving unchanged content does not rewrite the file`() = runTest {
    val dir = tempFolder.newFolder()
    val cache = FileAssetCache(dir)
    val items = listOf(asset("a1"), asset("a2"))
    cache.save(CachedList.TIMELINE, items)
    val file = File(dir, "timeline.json")
    // A rewrite would replace the file, so this sentinel mtime would be lost.
    assertTrue(file.setLastModified(1_000_000L))

    cache.save(CachedList.TIMELINE, items)

    assertEquals(1_000_000L, file.lastModified())
    assertEquals(items, cache.load(CachedList.TIMELINE))
    assertEquals(listOf("timeline.json"), dir.list()!!.toList())
  }

  @Test
  fun `saving changed content rewrites the file`() = runTest {
    val dir = tempFolder.newFolder()
    val cache = FileAssetCache(dir)
    cache.save(CachedList.TIMELINE, listOf(asset("a1")))
    val file = File(dir, "timeline.json")
    assertTrue(file.setLastModified(1_000_000L))

    cache.save(CachedList.TIMELINE, listOf(asset("a1"), asset("a2")))

    assertTrue(file.lastModified() > 1_000_000L)
    assertEquals(listOf(asset("a1"), asset("a2")), cache.load(CachedList.TIMELINE))
    assertEquals(listOf("timeline.json"), dir.list()!!.toList())
  }

  @Test
  fun `saving same-length but different content rewrites the file`() = runTest {
    val cache = cache()
    cache.save(CachedList.TIMELINE, listOf(asset("a1")))

    cache.save(CachedList.TIMELINE, listOf(asset("b1")))

    assertEquals(listOf(asset("b1")), cache.load(CachedList.TIMELINE))
  }

  @Test
  fun `different keys don't collide`() = runTest {
    val cache = cache()
    cache.save(CachedList.TIMELINE, listOf(asset("a1")))
    cache.save(CachedList.FAVORITES, listOf(asset("a2")))

    assertEquals(listOf(asset("a1")), cache.load(CachedList.TIMELINE))
    assertEquals(listOf(asset("a2")), cache.load(CachedList.FAVORITES))
  }

  @Test
  fun `save overwrites a previous value for the same key`() = runTest {
    val cache = cache()
    cache.save(CachedList.TIMELINE, listOf(asset("a1")))

    cache.save(CachedList.TIMELINE, listOf(asset("a2")))

    assertEquals(listOf(asset("a2")), cache.load(CachedList.TIMELINE))
  }

  @Test
  fun `clear removes every cached key`() = runTest {
    val cache = cache()
    cache.save(CachedList.TIMELINE, listOf(asset("a1")))
    cache.save(CachedList.FAVORITES, listOf(asset("a2")))

    cache.clear()

    assertNull(cache.load(CachedList.TIMELINE))
    assertNull(cache.load(CachedList.FAVORITES))
  }

  @Test fun `clear on an empty cache does not throw`() = runTest { cache().clear() }

  @Test
  fun `remove clears only the given key`() = runTest {
    val cache = cache()
    cache.save(CachedList.TIMELINE, listOf(asset("a1")))
    cache.save(CachedList.FAVORITES, listOf(asset("a2")))

    cache.remove(CachedList.FAVORITES)

    assertEquals(listOf(asset("a1")), cache.load(CachedList.TIMELINE))
    assertNull(cache.load(CachedList.FAVORITES))
  }

  @Test
  fun `remove on a key that was never cached does not throw`() = runTest {
    cache().remove(CachedList.TIMELINE)
  }

  @Test
  fun `a corrupt cache file is treated as nothing cached, not a crash`() = runTest {
    val dir = tempFolder.newFolder()
    File(dir, "timeline.json").writeText("not valid json")

    assertNull(FileAssetCache(dir).load(CachedList.TIMELINE))
  }
}
