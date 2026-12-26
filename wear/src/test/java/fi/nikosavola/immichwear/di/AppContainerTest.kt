package fi.nikosavola.immichwear.di

import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import coil3.asImage
import coil3.memory.MemoryCache
import fi.nikosavola.immichwear.data.FakeApiKeyCipher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppContainerTest {
  @Test
  fun `signing out drops the photos from memory and from disk`() {
    val container =
      AppContainer(ApplicationProvider.getApplicationContext(), apiKeyCipher = FakeApiKeyCipher())
    val memory = container.imageLoader.memoryCache!!
    val disk = container.imageLoader.diskCache!!
    val picture = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).asImage()
    memory[MemoryCache.Key("photo")] = MemoryCache.Value(picture)
    disk.openEditor("photo")!!.run {
      disk.fileSystem.write(metadata) {}
      disk.fileSystem.write(data) { writeUtf8("picture") }
      commit()
    }

    runBlocking { container.repository.signOut() }

    assertEquals(0L, memory.size)
    assertNull(disk.openSnapshot("photo")?.close())
  }
}
