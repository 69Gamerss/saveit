package app.videosaver

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps Android from stopping the app while something downloads. Shows a count, never a title. */
class DownloadService : LifecycleService() {
    private var watching: Job? = null
    private val downloads get() = (application as App).downloads

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.downloading), NotificationManager.IMPORTANCE_LOW))
        ServiceCompat.startForeground(this, 1, notification(downloads.all.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        watching?.cancel()
        watching = lifecycleScope.launch {
            downloads.all.collect { list ->
                if (list.none(Download::active)) {
                    ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf(startId)
                } else {
                    getSystemService(NotificationManager::class.java).notify(1, notification(list))
                    delay(700)
                }
            }
        }
        return START_NOT_STICKY
    }

    // Android 15 and later allow six hours a day of this. After that the downloads have to stop.
    override fun onTimeout(startId: Int, fgsType: Int) {
        downloads.all.value.filter(Download::active).forEach { downloads.cancel(it.id) }
        stopSelf()
    }

    private fun notification(list: List<Download>): Notification {
        val active = list.filter(Download::active)
        val part = if (active.isEmpty()) 0f else active.map(Download::progress).average().toFloat()
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.downloading)).setContentText(active.size.toString())
            .setProgress(100, (part * 100).toInt(), part == 0f).setOngoing(true).setOnlyAlertOnce(true).setSilent(true).build()
    }

    private companion object { const val CHANNEL = "downloads" }
}
