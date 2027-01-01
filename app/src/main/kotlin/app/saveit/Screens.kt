package app.saveit

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import java.io.File
import saveit.core.Failure

/** Things only the activity can do. */
class Actions(
    val paste: () -> String?, val copy: (String) -> Unit, val open: (Download) -> Boolean, val install: (File) -> Unit,
    val signIn: (Site, String?) -> Unit, val started: () -> Unit,
    /** Opens Instagram inside the app, after the sign-in if there is none yet. */ val browse: () -> Unit = {},
    /** Opens the settings page that has Samsung's Auto Blocker. Null on phones without one. */ val autoBlocker: (() -> Unit)? = null,
)

@StringRes fun Failure.text() = when (this) {
    Failure.SIGN_IN -> R.string.fail_sign_in
    Failure.GONE -> R.string.fail_gone
    Failure.BLOCKED -> R.string.fail_blocked
    Failure.SITE_CHANGED -> R.string.fail_changed
    Failure.NO_INTERNET -> R.string.fail_internet
    Failure.NO_SPACE -> R.string.fail_space
    Failure.UNSUPPORTED -> R.string.fail_unsupported
    Failure.UNKNOWN -> R.string.fail_unknown
}

@Composable
fun SaveItApp(model: MainViewModel, updates: UpdateViewModel, actions: Actions) {
    var settings by rememberSaveable { mutableStateOf(false) }
    // Kept here, so a look at the settings does not lose what was typed or where the list was.
    val link = rememberSaveable { mutableStateOf("") }
    val place = rememberLazyListState()
    BackHandler(settings) { settings = false }
    Surface { AnimatedContent(settings, transitionSpec = {
        val side = if (targetState) 1 else -1
        (slideInHorizontally(tween(300)) { side * it / 10 } + fadeIn(tween(220, 60))) togetherWith (slideOutHorizontally(tween(300)) { -side * it / 10 } + fadeOut(tween(90)))
    }, label = "page") { shown ->
        if (shown) SettingsScreen(model, updates, actions) { settings = false } else HomeScreen(model, updates, actions, link, place) { settings = true }
    } }
    model.sheet?.let { DownloadSheet(it, model, actions) }
}
