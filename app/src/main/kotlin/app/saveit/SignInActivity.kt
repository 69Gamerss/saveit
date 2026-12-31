package app.saveit

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch

/** The site's own sign-in page. The bar shows the real host, and the app takes only the cookies that remain. */
class SignInActivity : ComponentActivity() {
    private val site by lazy { Site.valueOf(intent.getStringExtra(SITE)!!) }
    private var host by mutableStateOf("")
    private var loaded by mutableIntStateOf(0)
    private var page: WebView? = null
    private var session = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        host = Uri.parse(site.signIn).host.orEmpty()
        setContent { SaveItTheme {
            val messages = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()
            val missing = stringResource(R.string.sign_in_missing)
            Scaffold(
                topBar = { SignInBar(host, ::finish) { if (!keep()) scope.launch { messages.showSnackbar(missing) } } },
                snackbarHost = { SnackbarHost(messages) },
            ) { inner ->
                Box(Modifier.padding(inner).fillMaxSize().imePadding()) {
                AndroidView(modifier = Modifier.fillMaxSize(), onRelease = WebView::destroy, factory = { context ->
                    WebView(context).apply {
                        forSites()
                        webViewClient = object : WebViewClient() {
                            // Sites try to open their own apps. Only web pages belong here.
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.scheme != "https"
                            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) { host = Uri.parse(url).host.orEmpty() }
                            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) { host = Uri.parse(url).host.orEmpty() }
                            // Without an answer here Android would close the whole app, with its downloads.
                            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { finish(); return true }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView, percent: Int) { loaded = percent }
                        }
                        page = this
                        session = WebSession.start(context, site, null) { loadUrl(site.signIn) }
                    }
                })
                if (loaded < 100) LinearProgressIndicator({ loaded / 100f }, Modifier.fillMaxWidth())
                }
            }
        } }
    }

    private fun keep(): Boolean {
        val cookies = WebSession.signIn(site) ?: return false
        (application as App).vault.save(site, cookies)
        setResult(RESULT_OK, Intent().putExtra(RETRY, intent.getStringExtra(RETRY)))
        finish()
        return true
    }

    override fun onDestroy() {
        if (isFinishing) {
            page?.destroy() // so that it cannot store anything afterwards
            WebSession.end(applicationContext, session)
        }
        super.onDestroy()
    }

    companion object { const val SITE = "site"; const val RETRY = "retry" }
}

/** The host has a line of its own. If it is still too long it loses its start, never its end: the end says whose page it is. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SignInBar(host: String, onCancel: () -> Unit, onDone: () -> Unit) = Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
    TopAppBar(
        title = { Text(stringResource(R.string.sign_in), maxLines = 1, style = MaterialTheme.typography.titleLarge) },
        navigationIcon = { Action(R.drawable.ic_close, R.string.cancel, onClick = onCancel) },
        actions = { Row(Modifier.padding(horizontal = 8.dp)) { SmallButton(stringResource(R.string.sign_in_done), strong = true, onClick = onDone) } },
    )
    Row(
        Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(start = 12.dp, end = 12.dp, bottom = 12.dp).fillMaxWidth()
            .clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Glyph(R.drawable.ic_lock, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.size(18.dp))
        Text(host, maxLines = 1, overflow = TextOverflow.StartEllipsis, style = MaterialTheme.typography.titleSmall)
    }
}
