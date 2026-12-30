package app.saveit

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import saveit.core.Choice
import saveit.core.Failure
import saveit.core.ListedVideo

/** Writes one picture per state to app/build/screens, for looking at. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w360dp-h780dp-xhdpi")
class ScreenshotTest(private val look: String) {
    @get:Rule val compose = createComposeRule()
    @get:Rule val folder = TemporaryFolder()

    private fun shoot(name: String, settle: Long = 600, before: () -> Unit = {}, content: @Composable () -> Unit) {
        when (look) { "dark" -> RuntimeEnvironment.setQualifiers("+night"); "large" -> RuntimeEnvironment.setFontScale(1.6f) }
        compose.mainClock.autoAdvance = false
        compose.setContent { SaveItTheme(content) }
        compose.mainClock.advanceTimeBy(settle)
        before()
        compose.mainClock.advanceTimeBy(settle)
        compose.onRoot().captureRoboImage("build/screens/$name-$look.png")
    }

    private fun item(title: String, status: Status, failure: Failure? = null, progress: Float = 0f, hidden: Boolean = false, choice: Choice = Choice.Video(720)) =
        Download("https://a.com/$title", title, choice, hidden, status = status, failure = failure, progress = progress)

    @Test fun empty() { val m = model(folder = folder.root); val u = updates(); shoot("empty") { SaveItApp(m, u, noActions) } }

    @Test fun downloads() {
        val m = model(folder = folder.root, items = listOf(
            item("Harbour at sunset", Status.DONE), item("Late set, live from the roof", Status.DONE, choice = Choice.Audio),
            item("Private clip", Status.DONE, hidden = true), item("Street food tour with a title long enough to need a second line here", Status.FAILED, Failure.SIGN_IN),
        ))
        Thread.sleep(700)
        m.downloads.add(listOf(item("Waiting for its turn", Status.WAITING)).map { it.copy(url = "x") })
        val u = updates(); shoot("downloads") { SaveItApp(m, u, noActions) }
    }

    @Test fun settings() {
        val m = model(FakeBackend().apply { signed += Site.INSTAGRAM }, folder.root); val u = updates()
        shoot("settings", before = { compose.onNodeWithContentDescription("Settings").performClick() }) { SaveItApp(m, u, noActions) }
    }

    private fun sheet(name: String, sheet: Sheet) { val m = model(folder = folder.root); shoot(name) { Surface { Column { SheetContent(sheet, m, noActions) } } } }
    @Test fun pick() = sheet("pick", Sheet.Pick("https://a.com", VideoDetails("A walk along the harbour at sunset", null, 61, listOf(1080, 720, 480, 240))))
    @Test fun many() = sheet("many", Sheet.PickMany("https://a.com", (1..36).map { ListedVideo("u$it", "Video number $it in this playlist") }, true))
    @Test fun signIn() = sheet("sign-in-needed", Sheet.Failed("https://www.instagram.com/p/1", Failure.SIGN_IN, ""))
    @Test fun changed() = sheet("site-changed", Sheet.Failed("https://www.facebook.com/1", Failure.SITE_CHANGED, ""))
    @Test fun reading() = sheet("reading", Sheet.Reading("https://a.com"))

    companion object { @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0}") fun looks() = listOf("light", "dark", "large") }
}
