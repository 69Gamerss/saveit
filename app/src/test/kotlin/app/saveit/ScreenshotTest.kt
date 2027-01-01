package app.saveit

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import saveit.core.Choice
import saveit.core.Failure
import saveit.core.ListedVideo

/** Writes one picture per state to app/build/screens, for looking at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w360dp-h780dp-xhdpi")
abstract class Screenshots(private val look: String) {
    @get:Rule val compose = createComposeRule()
    @get:Rule val folder = TemporaryFolder()
    @After fun finish() = finishQueues()

    private fun shoot(name: String, settle: Long = 600, before: () -> Unit = {}, after: Long = settle, content: @Composable () -> Unit) {
        when (look) { "dark" -> RuntimeEnvironment.setQualifiers("+night"); "large" -> RuntimeEnvironment.setFontScale(1.6f) }
        compose.mainClock.autoAdvance = false
        compose.setContent { SaveItTheme(content) }
        compose.mainClock.advanceTimeBy(settle)
        before()
        compose.mainClock.advanceTimeBy(after)
        compose.onRoot().captureRoboImage("build/screens/$name-$look.png")
    }

    private fun item(title: String, status: Status, failure: Failure? = null, progress: Float = 0f, hidden: Boolean = false, choice: Choice = Choice.Video(720)) =
        Download("https://a.com/$title", title, choice, hidden, status = status, failure = failure, progress = progress)

    @Test fun empty() { val m = model(folder = folder.root); val u = updates(); shoot("empty") { SaveItApp(m, u, noActions) } }

    private val finished = listOf(
        item("Harbour at sunset", Status.DONE), item("Late set, live from the roof", Status.DONE, choice = Choice.Audio),
        item("Private clip", Status.DONE, hidden = true), item("Street food tour with a title long enough to need a second line here", Status.FAILED, Failure.SIGN_IN)
            .copy(url = "https://www.instagram.com/p/1"),
    )

    private fun history(vararg extra: Download): MainViewModel {
        val list = extra.toList() + finished
        return model(folder = folder.root, items = list).also { m ->
            // The queue works on its own threads. Two run at a time, so wait until each item is where it should be.
            val end = System.currentTimeMillis() + 5000
            while (m.downloads.all.value.zip(list).any { (now, wanted) -> now.status != wanted.status || now.status == Status.RUNNING && now.progress != wanted.progress } && System.currentTimeMillis() < end) Thread.sleep(20)
        }
    }

    @Test fun downloads() { val m = history(); val u = updates(); shoot("downloads") { SaveItApp(m, u, noActions) } }

    /** One runs and stays running, so the other place in the queue finishes the rest. */
    @Test fun running() {
        val m = history(item("Two hours of rain on a tin roof", Status.RUNNING, progress = .64f)); val u = updates()
        shoot("running") { SaveItApp(m, u, noActions) }
        m.downloads.all.value.filter(Download::active).forEach { m.downloads.cancel(it.id) }
    }

    @Test fun mixed() {
        val m = history()
        val more = listOf(
            item("Two hours of rain on a tin roof", Status.RUNNING, progress = .64f), item("Interview, part two", Status.RUNNING, progress = .27f, choice = Choice.Audio),
            item("Waiting for its turn", Status.WAITING), item("Stopped halfway", Status.CANCELLED),
        )
        queue(m, more); val u = updates()
        shoot("mixed") { SaveItApp(m, u, noActions) }
    }

    /** Presentation only: puts items on the list as they are, without the queue. */
    @Suppress("UNCHECKED_CAST")
    private fun queue(m: MainViewModel, items: List<Download>, only: Boolean = false) {
        val field = Downloads::class.java.getDeclaredField("items").apply { isAccessible = true }
        (field.get(m.downloads) as kotlinx.coroutines.flow.MutableStateFlow<List<Download>>).value = if (only) items else items + m.downloads.all.value
    }

    @Test fun scrolled() {
        val m = history(); queue(m, List(6) { item("Earlier video ${it + 1}", Status.DONE) }); val u = updates()
        shoot("scrolled", before = { compose.onNode(hasScrollToIndexAction()).performTouchInput { swipeUp(durationMillis = 400) } }) { SaveItApp(m, u, noActions) }
    }

    /** Halfway through the moment when the colour draws back into the tile. */
    @Test fun settling() {
        val m = model(folder = folder.root); val u = updates()
        val going = item("Harbour at sunset", Status.RUNNING, progress = .97f); queue(m, listOf(going))
        shoot("settling", before = { queue(m, listOf(going.copy(status = Status.DONE, progress = 1f)), only = true); compose.mainClock.advanceTimeBy(300) }, after = 0) { SaveItApp(m, u, noActions) }
    }

    @Test fun typed() {
        val m = history(); val u = updates()
        shoot("typed", before = { compose.onNodeWithText("Video link").performTextInput("https://www.tiktok.com/@harbour/video/7301") }) { SaveItApp(m, u, noActions) }
    }

    @Test fun icon() = shoot("icon") {
        Box(Modifier.size(144.dp).clip(CircleShape).background(colorResource(R.color.icon))) { Image(painterResource(R.drawable.ic_launcher), null, Modifier.size(144.dp).scale(1.5f)) }
    }

    @Test fun narrow() {
        RuntimeEnvironment.setQualifiers("+w320dp-h640dp")
        val m = history(); queue(m, listOf(item("Private and still on its way", Status.RUNNING, progress = .8f, hidden = true))); val u = updates()
        shoot("narrow") { SaveItApp(m, u, noActions) }
    }

    @Test fun wide() {
        RuntimeEnvironment.setQualifiers("+w900dp-h500dp-land")
        val m = history(); val u = updates(); shoot("wide") { SaveItApp(m, u, noActions) }
    }

    @Test fun noLink() { val m = model(folder = folder.root); m.open("no link here"); val u = updates(); shoot("no-link") { SaveItApp(m, u, noActions) } }

    @Test fun deleting() {
        val m = history(); val u = updates()
        shoot("deleting", before = { compose.onAllNodesWithContentDescription("Remove")[2].performClick() }) { SaveItApp(m, u, noActions) }
    }

    private fun openSettings() { compose.onNodeWithContentDescription("Settings").performClick() }

    @Test fun settings() {
        val m = model(FakeBackend().apply { signed += Site.INSTAGRAM }, folder.root); val u = updates()
        shoot("settings", before = ::openSettings) { SaveItApp(m, u, noActions) }
    }

    @Test fun settingsUpdates() = waitingUpdate("settings-updates", noActions)
    @Test fun settingsSamsung() = waitingUpdate("settings-samsung", Actions({ null }, {}, { true }, {}, { _, _ -> }, {}, autoBlocker = {}))

    private fun waitingUpdate(name: String, actions: Actions) {
        val m = model(folder = folder.root)
        RuntimeEnvironment.getApplication().getSharedPreferences("u", android.content.Context.MODE_PRIVATE).edit().putString("latest", "1.1").putLong("checked", System.currentTimeMillis()).commit()
        val u = updates()
        shoot(name, before = {
            openSettings(); compose.mainClock.autoAdvance = true
            repeat(3) { compose.onNode(hasScrollAction()).performTouchInput { swipeUp() } }
        }) { SaveItApp(m, u, actions) }
    }

    @Test fun signInBar() = shoot("sign-in-bar") { Surface { Column { SignInBar("www.instagram.com", {}, {}); SignInBar("login.a-very-long-name-that-does-not-fit.accounts.example.com", {}, {}) } } }

    private fun sheet(name: String, sheet: Sheet) { val m = model(folder = folder.root); shoot(name) { Surface { SheetContent(sheet, m, noActions) } } }
    @Test fun pick() = sheet("pick", Sheet.Pick("https://a.com", VideoDetails("A walk along the harbour at sunset", null, 61, listOf(1080, 720, 480, 240))))
    @Test fun many() = sheet("many", Sheet.PickMany("https://a.com", (1..36).map { ListedVideo("u$it", "Video number $it in this playlist") }, true))
    @Test fun signIn() = sheet("sign-in-needed", Sheet.Failed("https://www.instagram.com/p/1", Failure.SIGN_IN, ""))
    @Test fun changed() = sheet("site-changed", Sheet.Failed("https://www.facebook.com/1", Failure.SITE_CHANGED, ""))
    @Test fun gone() = sheet("gone", Sheet.Failed("https://www.facebook.com/1", Failure.GONE, ""))
    @Test fun photo() = sheet("photo", Sheet.Pick("https://a.com", VideoDetails("harbour.walks story 3", null, null, emptyList(), photo = true)))
    @Test fun mixedList() = sheet("mixed-list", Sheet.PickMany("https://a.com", (1..9).map { ListedVideo("u$it", "harbour.walks Summer $it", photo = it % 3 == 0) }, false))
    /** Skies in different light, since the marks have to show on bright and dark pictures. */
    private fun pictures(count: Int) = (1..count).map { number ->
        val address = "https://a.fbcdn.net/$number.jpg"
        if (number % 5 != 0) Pictures.keep(address, android.graphics.Bitmap.createBitmap(180, 320, android.graphics.Bitmap.Config.RGB_565).also { bitmap ->
            val colors = listOf(0xFFF6F3EA to 0xFFE3B778, 0xFF0B1026 to 0xFF31456B, 0xFFBFE3F2 to 0xFF3D7C8F, 0xFFFFFFFF to 0xFFF2F4F7)[number % 4]
            android.graphics.Canvas(bitmap).drawPaint(android.graphics.Paint().apply {
                shader = android.graphics.LinearGradient(0f, 0f, 0f, 320f, colors.first.toInt(), colors.second.toInt(), android.graphics.Shader.TileMode.CLAMP)
            })
        }.asImageBitmap())
        ListedVideo("u$number", "harbour.walks Summer $number", photo = number % 3 == 0, thumbnail = address, seconds = if (number % 3 == 0) null else number * 7)
    }
    @Test fun pictures() = sheet("pictures", pictures(14).let { Sheet.PickMany("https://a.com", it, false, picked = setOf(it[1].key, it[2].key, it[6].key)) })
    @Test @Config(qualifiers = "w780dp-h360dp-land-xhdpi") fun picturesOnSide() =
        sheet("pictures-on-side", pictures(14).let { Sheet.PickMany("https://a.com", it, false, picked = setOf(it[1].key)) })
    @Test fun fewPictures() = sheet("few-pictures", pictures(3).let { Sheet.PickMany("https://a.com", it.map { one -> one.copy(photo = true) }, false) })
    @Test fun browseBar() = shoot("browse-bar") { Surface { Column { OnScreen.entries.forEach { BrowseBar(it, {}, {}) } } } }
    @Test fun browseBroken() = shoot("browse-broken") { Broken {} }
    @Test fun grid() = sheet("grid", pictures(14).mapIndexed { index, it -> it.copy(photo = false, seconds = null, post = index % 4 != 0) }.let { Sheet.PickMany("https://www.instagram.com/explore/", it, false, picked = setOf(it[1].key, it[5].key)) })
    @Test fun noStory() = sheet("no-story", Sheet.Failed("https://www.instagram.com/someone/?igsh=1", Failure.GONE, ""))
    @Test fun pickHidden() {
        val m = model(folder = folder.root).apply { changeHideNew(true) }
        shoot("pick-hidden") { Surface { SheetContent(Sheet.Pick("https://a.com", VideoDetails("A walk along the harbour at sunset", null, 61, listOf(2160, 1440, 1080, 720, 480))), m, noActions) } }
        m.changeHideNew(false)
    }
    @Test fun reading() = sheet("reading", Sheet.Reading("https://a.com"))

}

// One class for each look, because test classes can run side by side and the tests inside one cannot.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w360dp-h780dp-xhdpi")
class LightScreenshotTest : Screenshots("light")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w360dp-h780dp-xhdpi")
class DarkScreenshotTest : Screenshots("dark")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w360dp-h780dp-xhdpi")
class LargeScreenshotTest : Screenshots("large")
