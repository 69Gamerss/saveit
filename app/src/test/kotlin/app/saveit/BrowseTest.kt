package app.saveit

import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** The real app, but its sign-ins are not encrypted: there is no key store here. */
class PlainApp : App() {
    override val vault by lazy { CookieVault(this, object : Sealer { override fun seal(data: ByteArray) = data; override fun open(data: ByteArray) = data }) }
    override fun onCreate() {
        // Phones unpack the engine here. The empty folder makes it fail the ordinary way.
        applicationInfo.nativeLibraryDir = cacheDir.path
        super.onCreate()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PlainApp::class)
class BrowseTest {
    private val app get() = RuntimeEnvironment.getApplication() as App
    private val store get() = CookieManager.getInstance()
    private var screen: ActivityController<BrowseActivity>? = null
    @After fun close() { screen?.run { if (!get().isDestroyed) { get().finish(); pause().stop().destroy() } } }

    private fun find(view: View): WebView? = view as? WebView
        ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun open(signIn: String? = "sessionid=abc; csrftoken=x=y"): BrowseActivity {
        signIn?.let { app.vault.save(Site.INSTAGRAM, it) }
        val made = Robolectric.buildActivity(BrowseActivity::class.java).also { screen = it }.setup()
        idle()
        return made.get()
    }
    private val BrowseActivity.page get() = find(window.decorView)!!
    private fun BrowseActivity.wants(url: String) = client.shouldOverrideUrlLoading(page, object : WebResourceRequest {
        override fun getUrl() = Uri.parse(url)
        override fun isForMainFrame() = true
        override fun isRedirect() = false
        override fun hasGesture() = true
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    })

    @Test fun `opens the site signed in and at full height`() {
        store.setCookie("https://www.instagram.com/", "sessionid=somebody-else; Domain=.instagram.com")
        val browse = open()
        assertEquals("https://www.instagram.com/", shadowOf(browse.page).lastLoadedUrl)
        val cookies = store.getCookie("https://www.instagram.com/").split("; ").toSet()
        assertEquals(setOf("sessionid=abc", "csrftoken=x=y"), cookies)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, browse.page.layoutParams.height)
        assertTrue("${browse.page.measuredHeight}", browse.page.measuredHeight > browse.window.decorView.height / 2)
    }

    @Test fun `opens nothing but the site`() {
        val browse = open()
        listOf("https://www.instagram.com/someone/", "https://l.instagram.com/?u=x", "https://instagram.com/").forEach { assertFalse(it, browse.wants(it)) }
        listOf("http://www.instagram.com/", "https://instagram.com.evil.net/", "https://evilinstagram.com/", "instagram://user", "intent://a", "https://example.com/").forEach { assertTrue(it, browse.wants(it)) }
    }

    @Test fun `asks to sign in when there is no sign-in or the site ended it`() {
        val without = open(signIn = null)
        assertTrue(without.isFinishing)
        assertEquals(BrowseActivity.SIGN_IN, shadowOf(without).resultCode)
        val sentAway = open()
        sentAway.client.doUpdateVisitedHistory(sentAway.page, "https://www.instagram.com/accounts/login/?next=%2F", false)
        assertTrue(sentAway.isFinishing)
        assertFalse(app.vault.signedIn(Site.INSTAGRAM))
        val signedOut = open()
        store.setCookie("https://www.instagram.com/", "sessionid=; Domain=.instagram.com; Max-Age=0")
        store.removeAllCookies(null)
        signedOut.client.onPageFinished(signedOut.page, BrowseActivity.HOME)
        assertEquals(BrowseActivity.SIGN_IN, shadowOf(signedOut).resultCode)
        assertFalse(app.vault.signedIn(Site.INSTAGRAM))
    }

    @Test fun `leaving keeps the renewed sign-in and empties the store`() {
        val browse = open()
        store.setCookie("https://www.instagram.com/", "csrftoken=new; Domain=.instagram.com; Path=/; Secure")
        browse.finish()
        screen!!.pause().stop().destroy()
        idle()
        assertTrue(app.vault.header(Site.INSTAGRAM)!!.let { "sessionid=abc" in it && "csrftoken=new" in it })
        assertNull(store.getCookie("https://www.instagram.com/"))
        assertFalse(File(app.noBackupFilesDir, "web-session").exists())
    }

    @Test fun `a page that closes late leaves the next one alone`() {
        val old = WebSession.start(app, Site.INSTAGRAM, "sessionid=old") {}
        val new = WebSession.start(app, Site.FACEBOOK, "c_user=1") {}
        WebSession.end(app, old)
        assertEquals("c_user=1", store.getCookie("https://www.facebook.com/"))
        assertNull(store.getCookie("https://www.instagram.com/"))
        WebSession.end(app, new)
        assertNull(store.getCookie("https://www.facebook.com/"))
    }

    @Test fun `cookies left by a killed app are removed at the next start`() {
        WebSession.start(app, Site.INSTAGRAM, "sessionid=old") {}
        WebSession.cleanUp(app)
        idle()
        assertNull(store.getCookie("https://www.instagram.com/"))
    }

    @Test fun `takes only posts and the site's own pictures from a page`() {
        fun entry(link: String, picture: String = "https://a.cdninstagram.com/1.jpg", text: String = "Cats\\nmore") = """{"link":"$link","picture":"$picture","text":"$text"}"""
        val found = BrowseActivity.posts("[" + listOf(
            entry("https://www.instagram.com/p/AAAAA/?utm_source=x"), entry("https://www.instagram.com/someone/reel/BBBBB/", text = ""), entry("https://www.instagram.com/p/AAAAA/"),
            entry("https://www.instagram.com/p/CCCCC/", "https://evil.net/1.jpg"), entry("https://evil.net/p/DDDDD/"), entry("https://www.instagram.com/stories/someone/1/"), "7",
        ).joinToString() + "]")
        assertEquals(listOf("AAAAA", "BBBBB", "CCCCC").map { "https://www.instagram.com/p/$it/" }, found.map { it.url })
        assertEquals(listOf("Cats" to true, "Instagram" to false, "Cats" to true), found.map { it.title to it.post })
        assertEquals(listOf("https://a.cdninstagram.com/1.jpg", "https://a.cdninstagram.com/1.jpg", null), found.map { it.thumbnail })
        listOf(null, "null", "", "{", "\"text\"", "[]").forEach { assertTrue("$it", BrowseActivity.posts(it).isEmpty()) }
        assertEquals(60, BrowseActivity.posts((1..90).joinToString(prefix = "[", postfix = "]") { entry("https://www.instagram.com/p/AAAA$it/") }).size)
    }

    @Test fun `knows what is on screen`() {
        fun on(path: String) = OnScreen.of("https://www.instagram.com/$path")
        assertEquals(OnScreen.STORY, on("stories/some.one/123/"))
        assertEquals(OnScreen.HIGHLIGHT, on("stories/highlights/123/"))
        assertEquals(OnScreen.POST, on("some.one/p/ABCDEFG/?img_index=2"))
        assertEquals(OnScreen.REEL, on("reels/ABCDEFG/"))
        assertEquals(OnScreen.FEED, on(""))
        assertEquals(OnScreen.FEED, on("?variant=following"))
        listOf("some.one/", "explore/", "explore/search/keyword/?q=cats", "popular/cats/", "some.one/saved/all-posts/").forEach { assertEquals(it, OnScreen.GRID, on(it)) }
        listOf("direct/inbox/", "direct/t/12345678/", "accounts/edit/", "stories/", "reels/").forEach { assertEquals(it, OnScreen.NOTHING, on(it)) }
        assertEquals(OnScreen.NOTHING, OnScreen.of("https://example.com/"))
    }
}
