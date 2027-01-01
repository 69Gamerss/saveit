package app.saveit

import android.content.Context
import android.provider.Settings
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PlainApp::class)
class AutoBlockerTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()

    // Both daily checks count as done, so nothing goes out to the internet.
    @Before fun quiet() { app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putLong("engine checked", System.currentTimeMillis()).commit() }

    private fun settings(maker: String, latest: String?, then: (MainActivity) -> Unit) {
        ShadowBuild.setManufacturer(maker)
        app.getSharedPreferences("updates", Context.MODE_PRIVATE).edit().putString("latest", latest).putLong("checked", System.currentTimeMillis()).commit()
        val main = Robolectric.buildActivity(MainActivity::class.java).setup()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Updates").assertExists()
        then(main.get())
        main.pause().stop().destroy()
    }

    @Test fun `a Samsung phone with an update waiting gets a way to its security settings`() = settings("samsung", "99.0") { main ->
        compose.onNodeWithText("Auto Blocker").assertExists()
        compose.onNode(hasText("Open") and hasAnySibling(hasText("Auto Blocker") or androidx.compose.ui.test.hasAnyDescendant(hasText("Auto Blocker")))).performScrollTo().performClick()
        assertEquals(Settings.ACTION_SECURITY_SETTINGS, shadowOf(main).nextStartedActivity.action)
    }

    @Test fun `without an update there is nothing to turn off`() = settings("samsung", null) { compose.onNodeWithText("Auto Blocker").assertDoesNotExist() }

    @Test fun `other phones have no Auto Blocker`() = settings("Google", "99.0") { compose.onNodeWithText("Auto Blocker").assertDoesNotExist() }
}
