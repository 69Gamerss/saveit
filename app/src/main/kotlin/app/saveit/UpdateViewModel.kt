package app.saveit

import android.content.SharedPreferences
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data object CheckFailed : UpdateState
    data class Available(val version: String) : UpdateState
    data class Downloading(val version: String) : UpdateState

    /** @property opened true once Android's installer was shown, so turning the phone does not show it again */
    data class Downloaded(val version: String, val file: File, val opened: Boolean = false) : UpdateState
    data class Failed(val version: String, @StringRes val reason: Int) : UpdateState
}

class UpdateViewModel(
    private val updater: Updater,
    private val settings: SharedPreferences,
    val installed: String,
    private val now: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    private var job: Job? = null

    var state: UpdateState by mutableStateOf(UpdateState.Idle)
        private set

    /** 0 to 1 while downloading. */
    var progress by mutableFloatStateOf(0f)
        private set

    init {
        val known = settings.getString(LATEST, null)
        if (known != null && Updater.isNewer(known, than = installed)) state = UpdateState.Available(known)
        if (now() - settings.getLong(CHECKED, 0) !in 0 until TimeUnit.DAYS.toMillis(1)) look(asked = false)
    }

    /** The user asked, so there is always an answer. */
    fun check() {
        state = UpdateState.Checking
        look(asked = true)
    }

    private fun look(asked: Boolean) {
        job?.cancel()
        job = viewModelScope.launch {
            val latest = withContext(Dispatchers.IO) {
                try {
                    updater.latestVersion()
                } catch (e: IOException) {
                    Log.w("SaveIt", "No answer about new versions", e)
                    null
                }
            }
            if (latest != null) {
                settings.edit {
                    putString(LATEST, latest)
                    putLong(CHECKED, now())
                }
            }
            when {
                latest != null && Updater.isNewer(latest, than = installed) -> state = UpdateState.Available(latest)
                asked -> state = if (latest == null) UpdateState.CheckFailed else UpdateState.UpToDate
            }
        }
    }

    fun download() {
        val version = when (val current = state) {
            is UpdateState.Available -> current.version
            is UpdateState.Downloaded -> current.version
            is UpdateState.Failed -> current.version
            else -> return
        }
        job?.cancel()
        progress = 0f
        state = UpdateState.Downloading(version)
        job = viewModelScope.launch {
            state = withContext(Dispatchers.IO) {
                try {
                    UpdateState.Downloaded(version, updater.download(version) { progress = it })
                } catch (e: IOException) {
                    Log.w("SaveIt", "Update was not downloaded", e)
                    UpdateState.Failed(
                        version,
                        if (e is UntrustedUpdateException) R.string.update_untrusted else R.string.update_download_failed,
                    )
                }
            }
        }
    }

    fun installerOpened() {
        (state as? UpdateState.Downloaded)?.let { state = it.copy(opened = true) }
    }

    fun installerRefused() {
        (state as? UpdateState.Downloaded)?.let { state = UpdateState.Failed(it.version, R.string.update_not_opened) }
    }

    private companion object {
        const val LATEST = "latest"
        const val CHECKED = "checked"
    }
}
