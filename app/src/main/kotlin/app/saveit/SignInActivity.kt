package app.saveit

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch

/** The site's own sign-in page. The bar shows the real host, and the app takes only the cookies that remain. */
class SignInActivity : ComponentActivity() {
    private val site by lazy { Site.valueOf(intent.getStringExtra(SITE)!!) }
    private var host by mutableStateOf("")

    @OptIn(ExperimentalMaterial3Api::class)
    @SuppressLint("SetJavaScriptEnabled") // The sites' sign-in pages do not work without it.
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
                topBar = { TopAppBar(
                    title = { Text(host, maxLines = 1) },
                    navigationIcon = { IconButton(::finish) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.cancel)) } },
                    actions = { TextButton({ if (!keep()) scope.launch { messages.showSnackbar(missing) } }) { Text(stringResource(R.string.sign_in_done)) } },
                ) },
                snackbarHost = { SnackbarHost(messages) },
            ) { inner ->
                AndroidView(modifier = Modifier.padding(inner).fillMaxSize().imePadding(), onRelease = WebView::destroy, factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        webViewClient = object : WebViewClient() {
                            // Sites try to open their own apps. Only web pages belong here.
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.scheme != "https"
                            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) { host = Uri.parse(url).host.orEmpty() }
                            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) { host = Uri.parse(url).host.orEmpty() }
                        }
                        loadUrl(site.signIn)
                    }
                })
            }
        } }
    }

    private fun keep(): Boolean {
        val cookies = CookieManager.getInstance().getCookie("https://www.${site.domain}/") ?: return false
        if (site.proof != null && cookies.split(';').none { it.trim().startsWith("${site.proof}=") }) return false
        (application as App).vault.save(site, cookies)
        setResult(RESULT_OK, Intent().putExtra(RETRY, intent.getStringExtra(RETRY)))
        finish()
        return true
    }

    override fun onDestroy() {
        if (isFinishing) {
            CookieManager.getInstance().removeAllCookies(null)
            WebStorage.getInstance().deleteAllData()
        }
        super.onDestroy()
    }

    companion object { const val SITE = "site"; const val RETRY = "retry" }
}
