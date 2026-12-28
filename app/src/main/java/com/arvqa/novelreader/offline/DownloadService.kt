package com.arvqa.novelreader.offline

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import com.arvqa.novelreader.MainActivity
import com.arvqa.novelreader.NovelReaderApp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.data.DownloadIntent
import com.arvqa.novelreader.data.NovelCounts
import com.arvqa.novelreader.data.OfflineNovel
import com.arvqa.novelreader.incognito.IncognitoActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.concurrent.thread

private const val ACTION_PAUSE = "pause"
private const val ACTION_CANCEL = "cancel"
private const val CHANNEL = "downloads"
private const val TIME_LIMIT_MILLIS = 6 * 60 * 60 * 1000L

/**
 * Keeps the app alive, with a notification, while [Downloads] downloads chapters, so a
 * download goes on with the app closed or the screen off. It stops by itself when
 * nothing is left to download, and then says how the download ended.
 */
open class DownloadService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(Dispatchers.Main)
    private val app get() = application as NovelReaderApp
    private val downloads by lazy { app.downloads }

    /** Both modes can download at once. */
    private val progressId get() = if (app.incognito) 13 else 3
    private val endedId get() = if (app.incognito) 14 else 4
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "novelreader:downloads") }
    private var running: NovelCounts? = null
    private var drains = 0

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Chapter downloads", NotificationManager.IMPORTANCE_LOW))
        scope.launch {
            downloads.dao.novels().collect { novels ->
                running = novels.firstOrNull { it.novel.intent == DownloadIntent.Running }
                if (drains > 0) manager.notify(progressId, progress())
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> thread { downloads.dao.pauseRunning(null, System.currentTimeMillis()) }
            ACTION_CANCEL -> running?.let { downloads.cancel(it.novel.id) }
            else -> {
                startForeground(progressId, progress(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                getSystemService(NotificationManager::class.java).cancel(endedId)
                // The phone's processor would otherwise sleep with the screen off.
                if (!awake.isHeld) awake.acquire(TIME_LIMIT_MILLIS)
                drains++
                downloads.drain { last -> main.post { drained(last) } }
            }
        }
        if (drains == 0) stopSelf()
        return START_NOT_STICKY
    }

    /** Android 15 and later give this kind of service six hours a day, then call this. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        thread { downloads.dao.pauseRunning(PauseReason.TimeLimit.name, System.currentTimeMillis()) }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun drained(last: OfflineNovel?) {
        if (--drains > 0) return
        ended(last)?.let { text ->
            val notification = Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_download)
                .setContentTitle(nameOf(last) ?: "Chapter downloads")
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(openApp())
                .setAutoCancel(true)
                .build()
            getSystemService(NotificationManager::class.java).notify(endedId, notification)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** How the download of [novel] ended, when the reader didn't end it. */
    private fun ended(novel: OfflineNovel?): String? = when {
        novel == null -> null
        novel.intent == DownloadIntent.None -> "Download finished"
        novel.intent == DownloadIntent.Paused && novel.pauseReason != null -> "Download paused. ${pauseText(novel.pauseReason)}"
        else -> null
    }

    /** Notifications show outside the app, so incognito mode names nothing there. */
    private fun nameOf(novel: OfflineNovel?): String? = if (app.incognito) null else novel?.let { it.title ?: it.siteDomain }

    private fun progress(): Notification {
        val novel = running
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(nameOf(novel?.novel) ?: "Downloading chapters")
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "Pause", action(ACTION_PAUSE)).build())
            .addAction(Notification.Action.Builder(null, "Cancel", action(ACTION_CANCEL)).build())
        if (novel != null) {
            val chosen = novel.verified + novel.failed + novel.waiting
            builder.setContentText("${novel.verified} of $chosen chapters saved")
            builder.setProgress(chosen, novel.verified + novel.failed, false)
        }
        return builder.build()
    }

    // The launcher's intent brings the app back as it was, rather than opening a second copy.
    private fun openApp() = PendingIntent.getActivity(
        this, 0,
        if (app.incognito) Intent(this, IncognitoActivity::class.java) else Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
        PendingIntent.FLAG_IMMUTABLE,
    )

    private fun action(name: String) = PendingIntent.getService(
        this, name.hashCode(), Intent(this, javaClass).setAction(name), PendingIntent.FLAG_IMMUTABLE,
    )

    override fun onDestroy() {
        if (awake.isHeld) awake.release()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

/** [DownloadService] in the process of incognito mode. */
class IncognitoDownloadService : DownloadService()
