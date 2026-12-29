package fi.nikosavola.immichwear.di

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import coil3.asImage
import coil3.memory.MemoryCache
import fi.nikosavola.immichwear.data.FakeApiKeyCipher
import fi.nikosavola.immichwear.tile.PhotoComplicationService
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class AppContainerTest {
  private val app = ApplicationProvider.getApplicationContext<Application>()

  @Test
  fun `signing out drops the photos from memory and from disk`() {
    val container = AppContainer(app, apiKeyCipher = FakeApiKeyCipher())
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

  @Test
  fun `signing out asks the watch face to let go of its photo`() {
    val container = AppContainer(app, apiKeyCipher = FakeApiKeyCipher())

    runBlocking { container.repository.signOut() }

    val asked =
      shadowOf(app).broadcastIntents.single {
        it.action == "android.support.wearable.complications.ACTION_REQUEST_UPDATE_ALL"
      }
    assertEquals(
      ComponentName(app, PhotoComplicationService::class.java),
      asked.getParcelableExtra(
        "android.support.wearable.complications.EXTRA_PROVIDER_COMPONENT",
        ComponentName::class.java,
      ),
    )
  }
}
