package app.saveit

import android.annotation.SuppressLint
import android.content.Context
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import java.io.File

/** All web pages of the app share one cookie store. It holds something only while a page is open. */
internal object WebSession {
    private var latest = 0
    /** Exists while the store can hold cookies, also when the app was killed in between. */
    private fun mark(context: Context) = File(context.noBackupFilesDir, "web-session")

    /** Empties the store, fills in a saved sign-in, then calls [ready]. @return the number to end this session with */
    fun start(context: Context, site: Site, signIn: String?, ready: () -> Unit): Int {
        val session = ++latest
        mark(context).createNewFile()
        val store = CookieManager.getInstance()
        store.removeAllCookies {
            // The user can have left again by now.
            if (session != latest) return@removeAllCookies
            signIn?.split(';')?.map(String::trim)?.filter { '=' in it }?.forEach {
                val guarded = if (it.startsWith("${site.proof}=")) "; HttpOnly" else ""
                store.setCookie("https://www.${site.domain}/", "$it; Domain=.${site.domain}; Path=/; Secure$guarded")
            }
            ready()
        }
        return session
    }

    /** The next page can open before this one is gone. Then the store is not ours to empty any more. */
    fun end(context: Context, session: Int) { if (session == latest) { latest++; empty(context) } }

    fun cleanUp(context: Context) { if (mark(context).exists()) empty(context) }

    private fun empty(context: Context) {
        val at = latest
        val store = CookieManager.getInstance()
        // A page can have opened in the meantime, and then the mark is its mark.
        store.removeAllCookies { store.flush(); if (at == latest) mark(context).delete() }
        WebStorage.getInstance().deleteAllData()
    }

    /** What the site has set, or null while it has not signed the user in. */
    fun signIn(site: Site): String? = CookieManager.getInstance().getCookie("https://www.${site.domain}/")
        ?.takeIf { cookies -> site.proof == null || cookies.split(';').any { it.trim().startsWith("${site.proof}=") } }
}

@SuppressLint("SetJavaScriptEnabled") // The sites do not work without it.
internal fun WebView.forSites() {
    // Without this the page is told that the screen has no height, and most sites stay blank.
    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.allowFileAccess = false
    settings.allowContentAccess = false
}
