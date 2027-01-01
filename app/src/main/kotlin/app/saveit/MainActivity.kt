package app.saveit

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.io.File
import saveit.core.Failure
import saveit.core.Instagram
import saveit.core.InstagramLink
import saveit.core.Pornhub
import saveit.core.PornhubLink

class MainActivity : ComponentActivity() {
    private val app get() = application as App
    private val model by viewModels<MainViewModel> {
        viewModelFactory { initializer { MainViewModel(app.downloads, RealBackend(app), app.getSharedPreferences("settings", MODE_PRIVATE)) } }
    }
    private val updates by viewModels<UpdateViewModel> {
        viewModelFactory { initializer {
            val version = app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
            UpdateViewModel(Updater(app), app.getSharedPreferences("updates", MODE_PRIVATE), version)
        } }
    }
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private val signIn = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        model.refreshSignIns()
        if (result.resultCode == RESULT_OK) result.data?.getStringExtra(SignInActivity.RETRY)?.let(model::read)
    }

    private val browse = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        model.refreshSignIns()
        if (result.resultCode == BrowseActivity.SIGN_IN) signInFirst()
    }
    private val signInToBrowse: ActivityResultLauncher<Intent> = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        model.refreshSignIns()
        if (result.resultCode == RESULT_OK) openInstagram()
    }

    private fun openInstagram() = if (model.signedIn[Site.INSTAGRAM] == true) browse.launch(Intent(this, BrowseActivity::class.java)) else signInFirst()
    private fun signInFirst() = signInToBrowse.launch(Intent(this, SignInActivity::class.java).putExtra(SignInActivity.SITE, Site.INSTAGRAM.name))

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) receive(intent)
        val actions = Actions(
            paste = { getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString() },
            copy = { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("SaveIt", it)) },
            open = ::open,
            install = ::install,
            signIn = { site, retry -> signIn.launch(Intent(this, SignInActivity::class.java).putExtra(SignInActivity.SITE, site.name).putExtra(SignInActivity.RETRY, retry)) },
            started = { if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) },
            browse = ::openInstagram,
            // Samsung added it with its version of Android 14.
            autoBlocker = ::openSecurity.takeIf { Build.VERSION.SDK_INT >= 34 && Build.MANUFACTURER.equals("samsung", ignoreCase = true) },
        )
        setContent { SaveItTheme { SaveItApp(model, updates, actions) } }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); receive(intent) }

    private fun receive(intent: Intent) {
        // From the list of recent apps the last link would arrive once more.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) intent.getStringExtra(LINK)?.let(model::open)
    }

    private fun open(item: Download): Boolean = try {
        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(item.file), MediaSaver.any(item.choice)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        true
    } catch (_: ActivityNotFoundException) { false }

    private fun install(file: File) {
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            updates.installerOpened()
        } catch (_: ActivityNotFoundException) { updates.installerRefused() }
    }

    // Samsung documents no way to open Auto Blocker itself, so this stops one tap before it.
    private fun openSecurity() = try {
        startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
    } catch (_: ActivityNotFoundException) { startActivity(Intent(Settings.ACTION_SETTINGS)) }

    companion object { const val LINK = "link" }
}

internal class RealBackend(private val app: App) : Backend {
    override fun details(url: String) = when (val link = Pornhub.parse(url)) {
        is PornhubLink.Video -> PornhubVideo.read(link, app.vault.header(Site.PORNHUB)).details
        else -> app.engine.details(url)
    }
    override fun look(url: String, from: Int, whole: Boolean): Found {
        val link = Instagram.parse(url) ?: Instagram.stories(url) ?: return app.engine.look(url, from)
        return try { app.reels.found(link, whole) } catch (e: EngineException) {
            // The engine knows other ways to a post, though not to its photos.
            if (link !is InstagramLink.Post || e.failure == Failure.GONE) throw e
            app.engine.look(link.page, from)
        }
    }
    override fun list(link: PornhubLink): () -> saveit.core.ListPage? = PornhubList(link, app.vault.header(Site.PORNHUB))::more
    override fun engineVersion() = app.engine.version()
    override fun updateEngine() = app.engine.update()
    override fun signedIn(site: Site) = app.vault.signedIn(site)
    override fun forget(site: Site) = app.vault.forget(site)
    override fun delete(file: Uri) = app.saver.delete(file)
}
