package app.saveit

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import saveit.core.ListedVideo

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PlainApp::class)
class ShareTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()

    private fun shared(intent: Intent) = Robolectric.buildActivity(ShareActivity::class.java, intent).create().get().also { assertTrue(it.isFinishing) }

    @Test fun `a shared link goes to the main screen, as if the icon had opened it`() {
        val started = shadowOf(shared(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Look https://a.com/1"))).nextStartedActivity
        val icon = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(ComponentName(app, MainActivity::class.java))
        assertTrue(started.filterEquals(icon))
        assertEquals("Look https://a.com/1", started.getStringExtra(MainActivity.LINK))
        assertNull(shadowOf(shared(Intent(Intent.ACTION_SEND))).nextStartedActivity)
        assertNull(shadowOf(shared(Intent(Intent.ACTION_VIEW).putExtra(Intent.EXTRA_TEXT, "https://a.com"))).nextStartedActivity)
    }

    @Test fun `check Instagram is always there, and asks for the sign-in first`() {
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putLong("engine checked", System.currentTimeMillis()).commit()
        app.getSharedPreferences("updates", Context.MODE_PRIVATE).edit().putLong("checked", System.currentTimeMillis()).commit()
        fun opened(): Intent {
            val screen = Robolectric.buildActivity(MainActivity::class.java).setup()
            compose.onNodeWithText("Check Instagram").performClick()
            return shadowOf(screen.get()).nextStartedActivity.also { screen.pause().stop().destroy() }
        }
        val signIn = opened()
        assertEquals(SignInActivity::class.java.name, signIn.component?.className)
        assertEquals(Site.INSTAGRAM.name, signIn.getStringExtra(SignInActivity.SITE))
        (app as App).vault.save(Site.INSTAGRAM, "sessionid=abc")
        assertEquals(BrowseActivity::class.java.name, opened().component?.className)
    }

    @Test fun `the main screen reads the link it is given, first and later`() {
        // Both daily checks count as done, so nothing goes out to the internet.
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putLong("engine checked", System.currentTimeMillis()).commit()
        app.getSharedPreferences("updates", Context.MODE_PRIVATE).edit().putLong("checked", System.currentTimeMillis()).commit()
        val problem = app.getString(R.string.no_link)
        fun link(text: String) = Intent(app, MainActivity::class.java).putExtra(MainActivity.LINK, text)
        val first = Robolectric.buildActivity(MainActivity::class.java, link("nothing here")).setup()
        compose.onNodeWithText(problem).assertExists()
        first.pause().stop().destroy()
        val old = Robolectric.buildActivity(MainActivity::class.java, link("nothing here").addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)).setup()
        compose.onNodeWithText(problem).assertDoesNotExist()
        old.newIntent(link("nothing here"))
        compose.onNodeWithText(problem).assertExists()
        old.pause().stop().destroy()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w360dp-h780dp-xhdpi")
class TurnTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val folder = TemporaryFolder()
    @After fun finish() = finishQueues()

    @Test fun `turning the phone keeps what was chosen`() {
        val m = model(folder = folder.root)
        val turn = StateRestorationTester(compose)
        val list = Sheet.PickMany("https://a.com", listOf(ListedVideo("1", "One"), ListedVideo("2", "Two")), false)
        turn.setContent { SaveItTheme { Surface { SheetContent(list, m, noActions) } } }
        listOf("Two", "720p", "Hide from gallery").forEach { compose.onNodeWithText(it).performClick() }
        turn.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("One").assertIsOff()
        compose.onNodeWithText("Two").assertIsOn()
        compose.onNodeWithText("720p").assertIsSelected()
        compose.onNodeWithText("Hide from gallery").assertIsOn()
    }
}
