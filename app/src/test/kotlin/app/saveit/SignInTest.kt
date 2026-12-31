package app.saveit

import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class SignInTest {
    private fun find(view: View): WebView? = view as? WebView
        ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }

    @Test fun `every sign-in page gets the height of the screen`() = Site.entries.forEach { site ->
        val intent = Intent(RuntimeEnvironment.getApplication(), SignInActivity::class.java).putExtra(SignInActivity.SITE, site.name)
        val screen = Robolectric.buildActivity(SignInActivity::class.java, intent).setup()
        shadowOf(Looper.getMainLooper()).idle()
        val whole = screen.get().window.decorView
        val page = find(whole)!!
        assertEquals(site.signIn, shadowOf(page).lastLoadedUrl)
        // A WebView reports no height to its page unless it is asked to fill its place.
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, page.layoutParams.height)
        // The test has no real browser, so the page has a measured size only.
        assertEquals(whole.width, page.measuredWidth)
        assertTrue("${page.measuredHeight} of ${whole.height}", page.measuredHeight > whole.height / 2)
        screen.pause().stop().destroy()
    }
}
