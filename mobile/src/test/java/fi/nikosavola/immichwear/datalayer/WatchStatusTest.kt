package fi.nikosavola.immichwear.datalayer

import com.google.android.gms.wearable.Node
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class WatchStatusTest {
  @Test
  fun `a watch with the app is ready`() {
    val watch = FakeNode("a", "Pixel Watch")

    assertEquals(
      WatchStatus.Ready("a", "Pixel Watch"),
      watchStatus(withApp = listOf(watch), connected = listOf(watch)),
    )
  }

  @Test
  fun `a connected watch without the app is told apart from no watch`() {
    assertEquals(
      WatchStatus.AppMissing("a", "Pixel Watch"),
      watchStatus(withApp = emptyList(), connected = listOf(FakeNode("a", "Pixel Watch"))),
    )
    assertEquals(WatchStatus.NotConnected, watchStatus(emptyList(), emptyList()))
  }

  @Test
  fun `the watch with the app is chosen over another, and the nearest of several`() {
    val far = FakeNode("far", "Far", nearby = false)
    val near = FakeNode("near", "Near")
    val other = FakeNode("other", "Other")

    assertEquals(
      WatchStatus.Ready("near", "Near"),
      watchStatus(withApp = listOf(far, near), connected = listOf(other, far, near)),
    )
    assertEquals(
      WatchStatus.Ready("far", "Far"),
      watchStatus(withApp = listOf(far), connected = listOf(other, far)),
    )
  }

  @Test
  fun `a watch that gets the app is noticed without leaving the screen`() = runTest {
    val missing = WatchStatus.AppMissing("a", "Pixel Watch")
    val ready = WatchStatus.Ready("a", "Pixel Watch")
    val found = ArrayDeque(listOf(missing, ready))

    val seen = lookRepeatedly { found.removeFirst() }.take(2).toList()

    assertEquals(listOf(missing, ready), seen)
  }
}

private class FakeNode(
  private val id: String,
  private val name: String,
  private val nearby: Boolean = true,
) : Node {
  override fun getId() = id

  override fun getDisplayName() = name

  override fun isNearby() = nearby
}
