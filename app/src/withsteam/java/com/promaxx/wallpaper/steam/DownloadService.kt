package com.promaxx.wallpaper.steam

// Foreground service that runs one Workshop download with a progress notification,
// plus the Application class that owns the Steam session.
// Not compiled/run yet. Needs the manifest entries in manifest-additions.xml.

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class WallpaperApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var steam: SteamSession
    lateinit var downloader: WorkshopDownloader

    override fun onCreate() {
        super.onCreate()
        steam = SteamSession(TokenStore(this), appScope)
        downloader = WorkshopDownloader(steam, filesDir)   // app-private storage
    }
}

/** Accepts a full Workshop URL (…/filedetails/?id=123) or a bare number. Null if neither. */
fun parseWorkshopId(input: String): Long? {
    val s = input.trim()
    s.toLongOrNull()?.let { return it }
    return Regex("[?&]id=(\\d+)").find(s)?.groupValues?.get(1)?.toLongOrNull()
}

class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getLongExtra(EXTRA_ID, -1L) ?: -1L
        if (id <= 0) { stopSelf(); return START_NOT_STICKY }
        if (job?.isActive == true) return START_NOT_STICKY   // one download at a time

        ensureChannel()
        val first = notification("Starting download…", indeterminate = true)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, first)
        }

        val app = application as WallpaperApp
        // Mirror downloader progress into the notification.
        val watcher = scope.launch {
            app.downloader.state.collect { s ->
                if (s is DownloadState.Running) {
                    val pct = (s.percent * 100).toInt()
                    notify(notification("Downloading… $pct%", progress = pct))
                }
            }
        }
        job = scope.launch {
            try {
                app.downloader.download(id)
                notify(notification("Download finished", ongoing = false))
            } catch (e: Exception) {
                notify(notification("Download failed: ${e.message}", ongoing = false))
            } finally {
                watcher.cancel()
                stopForeground(STOP_FOREGROUND_DETACH)  // keep the final message visible
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Workshop downloads", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun notification(text: String, progress: Int = 0, indeterminate: Boolean = false, ongoing: Boolean = true): Notification =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)   // replace with your own icon
            .setContentTitle("Workshop download")
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .apply { if (progress > 0 || indeterminate) setProgress(100, progress, indeterminate) }
            .build()

    private fun notify(n: Notification) {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n)
    }

    companion object {
        private const val CHANNEL = "workshop_downloads"
        private const val NOTIF_ID = 42
        private const val EXTRA_ID = "workshop_id"

        fun start(context: Context, workshopId: Long) {
            val i = Intent(context, DownloadService::class.java).putExtra(EXTRA_ID, workshopId)
            context.startForegroundService(i)
        }
    }
}
