package fi.nikosavola.immichwear.ux

import android.app.Activity
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.wear.input.RemoteInputIntentHelper
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.TestImmichApp
import fi.nikosavola.immichwear.assumeFormOnWatch
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.string
import fi.nikosavola.immichwear.ui.MainActivity
import fi.nikosavola.immichwear.ui.detail.formatTakenAt
import fi.nikosavola.immichwear.ui.navigation.ImmichRoutes
import java.io.File
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

private const val QUIET_ROUNDS = 4
private const val QUIET_MILLIS = 25L
private const val PAST_THE_CACHE = 9
private const val CAPTION_GONE_MILLIS = 6_000L
private const val CLOCK_BACK_MILLIS = 5_000L
private const val CLOCK_PART = 9
private const val RESULT_GONE_MILLIS = 2_000L
private const val FAILURE_GONE_MILLIS = 10_000L
private const val DOUBLE_TAP_MILLIS = 1_000L
private const val TO_THE_TOP = 3
private const val LOW_ON_SCREEN = 0.9f

private const val SMALL_WATCH = "w192dp-h192dp-small-notlong-round-watch-xhdpi"
private const val LARGE_WATCH = "w227dp-h227dp-small-notlong-round-watch-xhdpi"

// A class for each size, because Gradle runs classes side by side.
class SmallWatchTasksTest : WatchTasksTest(SMALL_WATCH, font = 1f)

class LargeTextTasksTest : WatchTasksTest(SMALL_WATCH, font = 1.3f)

class LargeWatchTasksTest : WatchTasksTest(LARGE_WATCH, font = 1f)

/** Does what people open the app for, and keeps a storyboard and the cost of each task. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestImmichApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class WatchTasksTest(private val screen: String, private val font: Float) {
  private lateinit var server: DemoServer

  // The size and the account have to be set before the activity starts.
  @get:Rule(order = 0)
  val environment =
    object : ExternalResource() {
      @OptIn(DelicateCoilApi::class)
      override fun before() {
        RuntimeEnvironment.setQualifiers(screen)
        RuntimeEnvironment.setFontScale(font)
        server = DemoServer()
        val container = ApplicationProvider.getApplicationContext<TestImmichApp>().appContainer
        SingletonImageLoader.setUnsafe(
          container.imageLoader.newBuilder().components { add(server.photos) }.build(),
        )
        runBlocking { container.settingsStore.save(server.url, DEMO_KEY, DEMO_EMAIL) }
      }

      override fun after() = server.stop()
    }

  @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

  private val name = "${screen.substringBefore("-")}-font$font"
  private val journey by lazy { Journey(rule, File("build/journeys/$name"), ::settle) }

  // Waits until the app asks the server for nothing more, which Compose doesn't know about.
  private fun settle() {
    var quietRounds = 0
    var before: Int? = null
    while (quietRounds < QUIET_ROUNDS) {
      rule.waitForIdle()
      Thread.sleep(QUIET_MILLIS)
      val answered = server.answered
      if (answered != null && answered == before) quietRounds++ else quietRounds = 0
      before = answered
    }
    rule.waitForIdle()
  }

  private fun openApp() {
    journey.await(Regex("Latest photo"))
    settle()
  }

  private fun nameOf(photo: AssetDto) =
    Regex(Regex.escape(formatTakenAt(rule.activity, photo.localDateTime)))

  private fun swipeUp() {
    journey.swipe("swipe up", from = Offset(0.5f, 0.75f), to = Offset(0.5f, 0.2f))
    settle()
  }

  // Swipes on and makes sure that [next] is the photo on screen.
  private fun nextPhoto(next: AssetDto) {
    swipeUp()
    assertShows(next)
  }

  private fun assertShows(photo: AssetDto) {
    val shown = shownNodes().filter { !it.boundsInRoot.isEmpty }.mapNotNull { it.spokenLabel() }
    val photos = shown.filter { it.startsWith("Photo,") || it.startsWith("Video,") }
    assertTrue("$photos", nameOf(photo).containsMatchIn(photos.single()))
  }

  private fun shownNodes() = rule.onRoot().fetchSemanticsNode().tree()

  @Test
  fun `look at the latest photo and the one before it`() {
    openApp()
    journey.tap(Regex("Latest photo"))
    nextPhoto(server.library[1])
    journey.finish("latest-photos")
  }

  @Test
  fun `find a photo from two weeks ago`() {
    openApp()
    journey.tap(Regex("All photos"))
    settle()
    val index =
      server.library.indexOfFirst { it.localDateTime < LocalDate.now().minusDays(14).toString() }
    journey.tap(nameOf(server.library[index]))
    nextPhoto(server.library[index + 1])
    journey.finish("photo-from-two-weeks-ago")
  }

  @Test
  fun `find the photos of a day last year`() {
    openApp()
    journey.tap(Regex("All photos"))
    settle()
    journey.tap(Regex("Go to date"))
    settle()
    pickOneYearBack()
    val dayAfter = LocalDate.now().minusYears(1).plusDays(1)
    val newest = server.library.first { it.localDateTime < "$dayAfter" }
    journey.tap(nameOf(newest))
    val next = server.library[server.library.indexOf(newest) + 1]
    nextPhoto(next)
    journey.finish("day-last-year")
    journey.back()
    settle()
    assertTrue(journey.isShown(nameOf(next)))
    journey.back()
    settle()
    assertTrue(journey.isShown(nameOf(server.library.first())))
  }

  @Test
  fun `find the photos of a beach by saying so`() {
    openApp()
    journey.tap(Regex("Search"))
    describe("a day at the beach")
    journey.await(Regex("a day at the beach"))
    val (first, second) = server.beachPhotos
    journey.tap(nameOf(first))
    nextPhoto(second)
    journey.finish("describe-a-photo")
  }

  @Test
  fun `a search that wasn't understood is said again, and back leads home`() {
    openApp()
    journey.tap(Regex("Search"))
    describe("a day at the peach")
    journey.await(Regex("No photos found"))
    journey.tap(Regex("New search"))
    describe("a day at the beach")
    journey.await(nameOf(server.beachPhotos.first()))
    journey.finish("describe-again")
    journey.back()
    settle()
    journey.await(Regex("Albums"))
  }

  @Test
  fun `a search without words changes nothing`() {
    openApp()
    for (words in listOf(null, "  ")) {
      journey.tap(Regex("Search"))
      describe(words)
      journey.await(Regex("Search"))
    }
  }

  @Test
  fun `a watch without a way to enter text says so`() {
    openApp()
    shadowOf(rule.activity.application).checkActivities(true)
    journey.tap(Regex("Search"))
    settle()

    assertEquals(string(R.string.search_no_input), ShadowToast.getTextOfLatestToast())
  }

  // Answers the watch's own input, or cancels it without [words].
  private fun describe(words: String?) {
    val activity = shadowOf(rule.activity)
    val request = checkNotNull(activity.nextStartedActivityForResult).intent
    val input = RemoteInputIntentHelper.getRemoteInputsExtra(request)!!.single()
    val answer = Intent()
    RemoteInput.addResultsToIntent(
      arrayOf(input),
      answer,
      Bundle().apply { putCharSequence(input.resultKey, words) },
    )
    val code = if (words == null) Activity.RESULT_CANCELED else Activity.RESULT_OK
    rule.runOnUiThread { activity.receiveResult(request, code, answer.takeIf { words != null }) }
    settle()
  }

  // The picker starts on the year, at today or at the day of the list.
  private fun pickOneYearBack() {
    journey.swipe("swipe down", from = Offset(0.5f, 0.4f), to = Offset(0.5f, 0.55f))
    journey.tap(Regex("Next"))
    journey.tap(Regex("Next"))
    journey.tap(Regex("Confirm"))
    settle()
  }

  @Test
  fun `favorite the latest photo`() {
    openApp()
    journey.tap(Regex("Latest photo"))
    journey.tap(Regex("Add to favorites"))
    settle()
    journey.await(Regex("Remove from favorites"))
    journey.finish("favorite-latest-photo")
    assertTrue(server.library.first().id in server.favorites)
  }

  @Test
  fun `a favorite that couldn't be saved says so`() {
    openApp()
    journey.tap(Regex("Latest photo"))
    settle()
    server.isDown = true
    journey.tap(Regex("Add to favorites"))
    journey.await(Regex("Couldn't save"))
    // The text fades in.
    rule.mainClock.advanceTimeBy(DOUBLE_TAP_MILLIS)
    journey.finish("favorite-not-saved")
    rule.mainClock.advanceTimeBy(FAILURE_GONE_MILLIS)
    settle()
    assertShows(server.library.first())
    assertTrue(shownNodes().none { it.spokenLabel() == "Couldn't save" })
  }

  @Test
  fun `see the photos of this day years ago`() {
    openApp()
    journey.tap(Regex("Memories"))
    server.memoryPhotos.drop(1).take(3).forEach(::nextPhoto)
    journey.finish("memories")
  }

  @Test
  fun `show an album to someone`() {
    openApp()
    journey.tap(Regex("Albums"))
    settle()
    journey.tap(Regex("Lapland"))
    settle()
    journey.tap(nameOf(server.library[20]))
    nextPhoto(server.library[21])
    journey.finish("show-an-album")
  }

  @Test
  fun `the photo of the tile opens when it is tapped, also while the app is open`() {
    openApp()
    val (first, second) = server.library.filter { it.id in server.favorites }
    for (photo in listOf(first, second)) {
      tapTile(photo)
      assertShows(photo)
    }
    journey.back()
    settle()
    journey.await(Regex("Latest photo"))
  }

  @Test
  fun `the tile's favorite is followed by the next one, whatever list was open before`() {
    openApp()
    journey.tap(Regex("All photos"))
    settle()
    journey.tap(nameOf(server.library.first()))
    settle()
    val (first, second) = server.library.filter { it.id in server.favorites }
    tapTile(first)
    nextPhoto(second)
  }

  private fun tapTile(photo: AssetDto) {
    val intent =
      Intent(rule.activity, MainActivity::class.java)
        .putExtra(
          ImmichRoutes.EXTRA_START_DESTINATION,
          ImmichRoutes.assetDetailFromFavorites(photo.id),
        )
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    rule.runOnUiThread { instrumentation.callActivityOnNewIntent(rule.activity, intent) }
    settle()
  }

  @Test
  fun `see where and when a favorite was taken`() {
    openApp()
    journey.tap(Regex("Favorites"))
    settle()
    journey.tap(nameOf(server.library.first { it.id in server.favorites }))
    settle()
    journey.read(Regex("Rovaniemi"))
    journey.finish("where-and-when")
  }

  @Test
  fun `take a photo out of the favorites`() {
    openApp()
    val photo = nameOf(server.library.first { it.id in server.favorites })
    journey.tap(Regex("Favorites"))
    settle()
    journey.tap(photo)
    journey.tap(Regex("Remove from favorites"))
    settle()
    journey.back()
    settle()
    journey.finish("remove-a-favorite")
    assertTrue(shownNodes().none { it.spokenLabel()?.let(photo::containsMatchIn) == true })
  }

  @Test
  fun `see where the next photo was taken`() {
    openApp()
    journey.tap(Regex("Latest photo"))
    nextPhoto(server.library[1])
    journey.read(Regex("Rovaniemi"))
    journey.finish("where-the-next-photo")
  }

  @Test
  fun `the server goes down and comes back`() {
    openApp()
    server.isDown = true
    journey.tap(Regex("Albums"))
    journey.await(Regex("Retry"))
    server.isDown = false
    journey.tap(Regex("Retry"))
    settle()
    journey.await(Regex("Lapland"))
    journey.finish("server-down")
  }

  @Test
  fun `the server is down while looking at the latest photos`() {
    openApp()
    server.isDown = true
    journey.tap(Regex("Latest photo"))
    settle()
    swipeUp()
    server.isDown = false
    journey.tap(Regex("Couldn't load more"))
    settle()
    assertShows(server.library[1])
    journey.finish("latest-photos-server-down")
  }

  @Test
  fun `memories that arrive late don't move the other rows`() {
    openApp()
    val hold = CountDownLatch(1)
    server.memoriesHold = hold
    rule.activityRule.scenario.recreate()
    openApp()
    val before = controlPlaces()
    hold.countDown()
    settle()
    val after = controlPlaces()
    assertEquals(before, after.filterKeys { it in before })
  }

  private fun controlPlaces() =
    shownNodes()
      .filter { SemanticsActions.OnClick in it.config }
      .associate { it.spokenLabel()?.substringBefore(',') to it.boundsInRoot }

  @Test
  fun `the caption leaves the photo by itself and a tap brings it back`() {
    openApp()
    journey.tap(Regex("Latest photo"))
    settle()
    journey.await(Regex("Details"))
    rule.mainClock.advanceTimeBy(CAPTION_GONE_MILLIS)
    rule.waitForIdle()
    assertTrue(shownNodes().none { it.spokenLabel() == "Details" })
    rule.onRoot().performTouchInput { click(center) }
    rule.mainClock.advanceTimeBy(DOUBLE_TAP_MILLIS)
    journey.await(Regex("Details"))
  }

  @Test
  fun `the clock doesn't come back over content that was scrolled`() {
    openApp()
    for (screen in listOf("Albums", "Settings")) {
      journey.tap(Regex(screen))
      settle()
      swipeUp()
      val scrolled = clockArea()
      rule.mainClock.advanceTimeBy(CLOCK_BACK_MILLIS)
      settle()
      assertArrayEquals(screen, scrolled, clockArea())
      journey.back()
      settle()
    }
  }

  // Screen readers don't get to know the clock, so this looks at the pixels in its place.
  private fun clockArea(): IntArray {
    val frame = rule.drawTopWindow()
    val (width, height) = frame.width / 3 to frame.height / CLOCK_PART
    return IntArray(width * height).also { frame.getPixels(it, 0, width, width, 0, width, height) }
  }

  @Test
  fun `signing in on the phone for the first time brings up the photos`() {
    val container = ApplicationProvider.getApplicationContext<TestImmichApp>().appContainer
    runBlocking { container.settingsStore.clear() }
    rule.activityRule.scenario.recreate()
    journey.tap(Regex("Connect"))
    settle()
    runBlocking { container.repository.connect(server.url, DEMO_KEY) }
    settle()
    journey.await(Regex("Latest photo"))
    journey.finish("first-sign-in")
  }

  @Test
  fun `no screen has text or controls that are cut, small or unnamed`() {
    val sweep = ScreenSweep(rule, File("build/screen-sweep/$name"), round = true, settle = ::settle)
    openApp()
    sweep.walk("home")
    journey.tap(Regex("Settings"))
    sweep.walk("settings")
    journey.back()
    journey.tap(Regex("Albums"))
    settle()
    sweep.walk("albums")
    journey.tap(Regex("Lapland"))
    settle()
    sweep.walk("album")
    journey.back()
    journey.tap(Regex("Kitchen"))
    settle()
    sweep.walk("empty-album")
    journey.back()
    journey.back()
    for (list in listOf("Favorites", "All photos")) {
      journey.tap(Regex(list))
      settle()
      sweep.walk(list.filter(Char::isLetter), maxSwipes = 2)
      journey.back()
    }
    journey.tap(Regex("All photos"))
    settle()
    // Not the picker, which lets the columns next to the current one run off the screen.
    journey.tap(Regex("Go to date"))
    pickOneYearBack()
    sweep.walk("day", maxSwipes = 0)
    // The oldest photos are younger than two years.
    journey.tap(Regex("Go to date"))
    pickOneYearBack()
    sweep.walk("empty-day", maxSwipes = 0)
    repeat(3) { journey.back() }
    journey.tap(Regex("Search"))
    describe("the whole family on the beach in the evening sun")
    sweep.walk("search")
    journey.tap(Regex("New search"))
    describe("a unicorn")
    sweep.walk("search-empty", maxSwipes = 0)
    journey.back()
    journey.tap(Regex("Latest photo"))
    settle()
    sweep.walk("photo", maxSwipes = 0)
    journey.tap(Regex("Details"))
    sweep.walk("details")
    assertEquals("", sweep.problems.joinToString("\n"))
  }

  @Test
  fun `a sign-in that failed is explained above the form`() {
    assumeFormOnWatch()
    val sweep = ScreenSweep(rule, File("build/screen-sweep/$name"), round = true, settle = ::settle)
    openApp()
    journey.tap(Regex("Settings"))
    journey.tap(Regex("Sign out"))
    journey.tap(Regex("Sign out"))
    settle()
    val fields = rule.onAllNodes(hasSetTextAction())
    fields[0].performTextInput("localhost:1")
    fields[1].performTextInput(DEMO_KEY)
    journey.tap(Regex("Connect"))
    rule.mainClock.advanceTimeBy(RESULT_GONE_MILLIS)
    journey.await(Regex("start the address with http"))
    sweep.walk("sign-in-failed")
    assertEquals("", sweep.problems.joinToString("\n"))
  }

  @Test
  fun `the screens for trouble are as readable as the others`() {
    val sweep = ScreenSweep(rule, File("build/screen-sweep/$name"), round = true, settle = ::settle)
    openApp()
    server.lacksSearch = true
    journey.tap(Regex("Search"))
    describe("beach")
    sweep.walk("search-turned-off")
    journey.back()
    server.isDown = true
    journey.tap(Regex("Latest photo"))
    settle()
    swipeUp()
    sweep.walk("no-more-photos", maxSwipes = 0)
    server.isDown = false
    journey.back()
    journey.tap(Regex("All photos"))
    settle()
    journey.tap(nameOf(server.library[3]))
    settle()
    sweep.walk("video", maxSwipes = 0)
    server.isDown = true
    repeat(PAST_THE_CACHE) { swipeUp() }
    sweep.walk("not-loaded", maxSwipes = 0)
    journey.back()
    journey.back()
    journey.tap(Regex("All photos"))
    settle()
    sweep.walk("offline")
    journey.back()
    journey.tap(Regex("Albums"))
    settle()
    sweep.walk("error")
    journey.back()
    journey.tap(Regex("Settings"))
    journey.tap(Regex("Sign out"))
    sweep.walk("sign-out")
    journey.tap(Regex("Sign out"))
    settle()
    sweep.walk("sign-in")
    journey.back()
    settle()
    sweep.walk("not-connected")
    assertEquals("", sweep.problems.joinToString("\n"))
  }

  @Test
  fun `a slow server shows that it is being waited for`() {
    val sweep = ScreenSweep(rule, File("build/screen-sweep/$name"), round = true, settle = ::settle)
    openApp()
    val hold = CountDownLatch(1)
    server.hold = hold
    for (list in listOf("All photos", "Albums")) {
      journey.tap(Regex(list))
      journey.await(Regex("Loading"))
      sweep.walk("slow-${list.filter(Char::isLetter)}", maxSwipes = 0)
      journey.back()
    }
    journey.tap(Regex("Latest photo"))
    swipeUp()
    journey.await(Regex("Loading"))
    sweep.walk("slow-next-photos", maxSwipes = 0)
    // The list arrives, and its pictures take longer.
    server.hold = null
    server.picturesHold = CountDownLatch(1)
    hold.countDown()
    settle()
    repeat(PAST_THE_CACHE) { swipeUp() }
    journey.await(Regex("Loading"))
    sweep.walk("slow-photo", maxSwipes = 0)
    server.picturesHold?.countDown()
    assertEquals("", sweep.problems.joinToString("\n"))
  }

  @Test
  fun `a photo that wasn't loaded can be asked for again`() {
    val sweep = ScreenSweep(rule, File("build/screen-sweep/$name"), round = true, settle = ::settle)
    openApp()
    journey.tap(Regex("Latest photo"))
    settle()
    server.lacksPictures = true
    repeat(PAST_THE_CACHE) { swipeUp() }
    rule.onRoot().performTouchInput { click(Offset(centerX, height * LOW_ON_SCREEN)) }
    rule.mainClock.advanceTimeBy(DOUBLE_TAP_MILLIS)
    journey.await(Regex("Details"))
    settle()
    sweep.walk("no-picture", maxSwipes = 0)
    server.lacksPictures = false
    journey.tap(Regex("Tap to retry"))
    settle()
    assertTrue(shownNodes().none { it.spokenLabel()?.contains("Tap to retry") == true })
    assertEquals("", sweep.problems.joinToString("\n"))
  }

  @Test
  fun `a double pinch goes on to the next photo, but not while it is zoomed`() {
    openApp()
    val favorites = server.favorites.toSet()
    journey.tap(Regex("Latest photo"))
    settle()
    assertPinchGoesTo(server.library[1])
    assertPinchGoesTo(server.library[2])
    doubleTap()
    assertTrue(rule.pinchActions().isEmpty())
    doubleTap()
    assertPinchGoesTo(server.library[3])
    if (!journey.isShown(Regex("Details"))) rule.onRoot().performTouchInput { click(center) }
    rule.mainClock.advanceTimeBy(DOUBLE_TAP_MILLIS)
    journey.tap(Regex("Details"))
    settle()
    assertPinchScrolls("details")
    journey.back()
    assertPinchGoesTo(server.library[4])
    assertEquals(favorites, server.favorites)
  }

  private fun assertPinchGoesTo(photo: AssetDto) {
    rule.pinch()
    settle()
    assertShows(photo)
  }

  private fun doubleTap() {
    rule.onRoot().performTouchInput { doubleClick(center) }
    settle()
  }

  @Test
  fun `a double pinch scrolls every list, also after another one and on the way back`() {
    openApp()
    assertPinchScrolls("home")
    for (list in listOf("All photos", "Favorites")) {
      journey.tap(Regex(list))
      settle()
      assertPinchScrolls(list)
      journey.back()
      settle()
      assertPinchScrolls("home after $list")
    }
    journey.tap(Regex("Albums"))
    for (album in listOf("Garden", "Lapland")) {
      settle()
      assertPinchScrolls("albums before $album")
      journey.tap(Regex(album))
      settle()
      assertPinchScrolls(album)
      journey.back()
    }
  }

  // Goes back up first, because the gesture stops at the end of a list.
  private fun assertPinchScrolls(list: String) {
    repeat(TO_THE_TOP) { rule.onRoot().performTouchInput { swipeDown() } }
    settle()
    val before = shownNodes().map { it.positionInRoot }
    rule.pinch()
    settle()
    assertNotEquals(list, before, shownNodes().map { it.positionInRoot })
  }

  @Test
  fun `a double pinch never signs out`() {
    openApp()
    journey.tap(Regex("Settings"))
    settle()
    assertTrue(rule.pinchActions().isEmpty())
    journey.tap(Regex("Sign out"))
    settle()
    assertTrue(rule.pinchActions().isEmpty())
  }
}
