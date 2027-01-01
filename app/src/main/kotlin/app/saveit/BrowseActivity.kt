package app.saveit

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONTokener
import saveit.core.Instagram
import saveit.core.InstagramLink
import saveit.core.ListedVideo

/** What the save button would act on. Messages are left alone on purpose. */
enum class OnScreen(@param:StringRes val label: Int) {
    STORY(R.string.save_story), HIGHLIGHT(R.string.save_highlight), POST(R.string.save_post), REEL(R.string.save_reel),
    /** Posts below each other. Their addresses are in the page, not in the address bar. */
    FEED(R.string.save_post),
    /** Small pictures side by side, as in a search or on a profile. */
    GRID(R.string.save_grid),
    NOTHING(R.string.save_nothing);

    companion object {
        fun of(address: String): OnScreen = when (Instagram.parse(address)) {
            is InstagramLink.Story -> STORY
            is InstagramLink.Highlight -> HIGHLIGHT
            is InstagramLink.Post -> if ("/reel" in address) REEL else POST
            null -> if (!Instagram.isSite(address)) NOTHING else when (Uri.parse(address).pathSegments.firstOrNull()) { null -> FEED; in NO_POSTS -> NOTHING; else -> GRID }
        }
        private val NO_POSTS = setOf("direct", "accounts", "stories", "reels")
    }
}

/** Instagram's own site, already signed in, with a button that lists what is on screen for choosing. */
class BrowseActivity : ComponentActivity() {
    private val app get() = application as App
    private val model by viewModels<MainViewModel> {
        viewModelFactory { initializer { MainViewModel(app.downloads, RealBackend(app), app.getSharedPreferences("settings", MODE_PRIVATE), browsing = true) } }
    }
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private val messages = SnackbarHostState()
    private var page: WebView? = null
    private var session = 0
    private var address by mutableStateOf(HOME)
    private var loaded by mutableIntStateOf(0)
    private var back by mutableStateOf(false)
    private var broken by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val signIn = app.vault.header(Site.INSTAGRAM) ?: return signInAgain()
        val actions = Actions(
            paste = { null }, copy = { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("SaveIt", it)) },
            open = { false }, install = {}, signIn = { _, _ -> signInAgain() },
            started = {
                if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                say(R.string.browse_started)
            },
        )
        setContent { SaveItTheme {
            val choosing = model.sheet != null
            // Stories run on by themselves.
            LaunchedEffect(choosing) { if (choosing) page?.onPause() else page?.onResume() }
            BackHandler(back) { broken = false; page?.goBack() }
            Scaffold(bottomBar = { BrowseBar(OnScreen.of(address), ::finish, ::save) }, snackbarHost = { SnackbarHost(messages) }) { inner ->
                Box(Modifier.padding(inner).consumeWindowInsets(inner).fillMaxSize().imePadding()) {
                    AndroidView(modifier = Modifier.fillMaxSize(), onRelease = WebView::destroy, factory = { context ->
                        WebView(context).apply {
                            forSites()
                            settings.mediaPlaybackRequiresUserGesture = false
                            webViewClient = client
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView, percent: Int) { loaded = percent }
                            }
                            page = this
                            session = WebSession.start(context, Site.INSTAGRAM, signIn) { loadUrl(HOME) }
                        }
                    })
                    if (broken) Broken { broken = false; page?.reload() }
                    else if (loaded < 100) LinearProgressIndicator({ loaded / 100f }, Modifier.fillMaxWidth())
                }
            }
            model.sheet?.let { DownloadSheet(it, model, actions) }
        } }
    }

    internal val client = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val host = request.url.host.orEmpty().lowercase()
            if (request.url.scheme == "https" && (host == "instagram.com" || host.endsWith(".instagram.com"))) return false
            // The site also tries to open its own app. That needs no message.
            if (request.url.scheme == "https" && request.isForMainFrame) say(R.string.browse_outside)
            return true
        }
        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) = moved(view, url)
        // The site changes most pages without loading one.
        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) = moved(view, url)
        override fun onPageFinished(view: WebView, url: String) { if (!broken && WebSession.signIn(Site.INSTAGRAM) == null) signInAgain() }
        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) { if (request.isForMainFrame) broken = true }
        // Without an answer here Android would close the whole app, with its downloads.
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { finish(); return true }
    }

    private fun moved(view: WebView, url: String) {
        address = url
        back = view.canGoBack()
        if (Uri.parse(url).path.orEmpty().startsWith("/accounts/login")) signInAgain()
    }

    private fun save() {
        val at = address
        when (OnScreen.of(at)) {
            OnScreen.FEED -> page?.evaluateJavascript(POST_ON_SCREEN) { answer ->
                val link = value(answer) as? String
                // The page wrote this, so it only counts if it is a post on the site.
                if (link != null && Instagram.parse(link) is InstagramLink.Post) model.read(link) else say(R.string.browse_none)
            }
            OnScreen.GRID -> page?.evaluateJavascript(POSTS_ON_PAGE) { answer -> posts(answer).let { if (it.isEmpty()) say(R.string.browse_empty) else model.choose(at, it) } }
            else -> model.read(at)
        }
    }

    private fun say(@StringRes text: Int) {
        messages.currentSnackbarData?.dismiss()
        lifecycleScope.launch { messages.showSnackbar(getString(text)) }
    }

    private fun signInAgain() {
        if (isFinishing) return
        app.vault.forget(Site.INSTAGRAM)
        setResult(SIGN_IN)
        finish()
    }

    override fun onPause() { page?.onPause(); super.onPause() }
    override fun onResume() { super.onResume(); if (model.sheet == null) page?.onResume() }

    override fun onStop() {
        // The site renews the session now and then.
        if (page != null && app.vault.signedIn(Site.INSTAGRAM)) WebSession.signIn(Site.INSTAGRAM)?.let { app.vault.save(Site.INSTAGRAM, it) }
        super.onStop()
    }

    override fun onDestroy() {
        if (isFinishing && page != null) {
            page?.destroy() // so that it cannot store anything afterwards
            WebSession.end(applicationContext, session)
        }
        super.onDestroy()
    }

    companion object {
        const val SIGN_IN = RESULT_FIRST_USER
        const val HOME = "https://www.instagram.com/"
        /** The address of the post in the middle of the screen. */
        internal const val POST_ON_SCREEN = """(function () {
            var middle = innerHeight / 2;
            var post = Array.from(document.querySelectorAll('article')).find(function (it) {
                var place = it.getBoundingClientRect();
                return place.top <= middle && place.bottom >= middle;
            });
            var link = post && Array.from(post.querySelectorAll('a[href]')).find(function (it) { return /\/(p|reels?|tv)\/(?!audio\/)[\w-]{5,}/.test(it.pathname); });
            return link ? link.href : null;
        })()"""
        /** From the top of the screen down. The page keeps only what is near the screen. */
        internal const val POSTS_ON_PAGE = """(function () {
            var found = {};
            Array.from(document.querySelectorAll('a[href]')).forEach(function (it) {
                var place = it.getBoundingClientRect(), picture = it.querySelector('img');
                if (!picture || !place.width || place.bottom <= 0 || found[it.pathname] || !/\/(p|reels?|tv)\/(?!audio\/)[\w-]{5,}/.test(it.pathname)) return;
                found[it.pathname] = { link: it.href, picture: picture.currentSrc || picture.src, text: picture.alt };
            });
            return Object.keys(found).map(function (it) { return found[it]; });
        })()"""
        private const val MOST = 60

        private fun value(answer: String?): Any? = try { JSONTokener(answer.orEmpty()).nextValue() } catch (_: JSONException) { null }

        /** The page wrote this, so only posts on the site and pictures from its own servers count. */
        internal fun posts(answer: String?): List<ListedVideo> {
            val list = value(answer) as? JSONArray ?: return emptyList()
            return (0 until list.length()).asSequence().mapNotNull(list::optJSONObject).mapNotNull { entry ->
                val link = entry.optString("link")
                val post = Instagram.parse(link) as? InstagramLink.Post ?: return@mapNotNull null
                val title = entry.optString("text").lineSequence().first().trim().take(50).ifEmpty { "Instagram" }
                ListedVideo(post.page, title, thumbnail = entry.optString("picture").takeIf(Instagram::isMediaServer), post = OnScreen.of(link) != OnScreen.REEL)
            }.distinctBy(ListedVideo::key).take(MOST).toList()
        }
    }
}

@Composable
internal fun BrowseBar(shown: OnScreen, onClose: () -> Unit, onSave: () -> Unit) = Row(
    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
        // Without the keyboard: it covers this bar.
        .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
    Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
) {
    val ready = shown != OnScreen.NOTHING
    Action(R.drawable.ic_close, R.string.browse_close, MaterialTheme.colorScheme.onSurface, onClose)
    BigButton(stringResource(shown.label), Modifier.weight(1f), enabled = ready, icon = R.drawable.ic_get.takeIf { ready }, onClick = onSave)
}

@Composable
internal fun Broken(onRetry: () -> Unit) = Column(
    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(24.dp), Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
) {
    Text(stringResource(R.string.fail_internet), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleLarge)
    BigButton(stringResource(R.string.retry), onClick = onRetry)
}
