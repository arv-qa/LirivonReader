package com.arvqa.novelreader.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.arvqa.novelreader.R
import com.arvqa.novelreader.feedback.SessionLog
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private const val CHANNEL = "updates"
private const val JOB = 1

/** Checks GitHub once a day, when online and the battery isn't low, and notifies about a newer release once. */
class UpdateJob : JobService() {

    override fun onStartJob(params: JobParameters): Boolean {
        thread(name = "update-check") {
            try {
                check()
            } catch (e: Exception) {
                SessionLog.log("Update check failed: ${e.javaClass.simpleName}: ${e.message}", e)
            }
            jobFinished(params, false)
        }
        return true
    }

    /** Android ended the job early, so it runs it again later. */
    override fun onStopJob(params: JobParameters): Boolean = true

    private fun check() {
        val prefs = updatePrefs(this)
        val (release, etag) = try {
            latestRelease(prefs.getString("etag", null))
        } catch (e: IOException) {
            SessionLog.log("Update check failed: ${e.javaClass.simpleName}: ${e.message}", e)
            null
        } ?: return // Unchanged since the last check, or offline: try again tomorrow.
        val current = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        SessionLog.log("Update check: latest is ${release.tag}")
        if (isNewer(release.tag, current) && prefs.getString("notified", null) != release.tag) {
            notify(release)
            prefs.edit().putString("notified", release.tag).apply()
        }
        prefs.edit().putString("etag", etag).apply()
    }

    private fun notify(release: Release) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val download = PendingIntent.getActivity(
            this, 0,
            Intent(Intent.ACTION_VIEW, Uri.parse(release.downloadUrl)),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notes = plainNotes(release.notes)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_reader_mode)
            .setContentTitle("NovelReader ${release.tag} is available")
            .setContentText("Tap to download")
            .setStyle(Notification.BigTextStyle().bigText("Tap to download.\n\n$notes"))
            .setContentIntent(download)
            .setAutoCancel(true)
            .build()
        manager.notify(1, notification)
    }

    companion object {
        fun schedule(context: Context) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            val job = ComponentName(context, UpdateJob::class.java)
            // Scheduling it again would start the day over.
            if (jobs.getPendingJob(JOB)?.service == job) return
            // Versions before this one used WorkManager, which kept its own jobs and files.
            if (Build.VERSION.SDK_INT >= 34) jobs.cancelInAllNamespaces() else jobs.cancelAll()
            context.noBackupFilesDir.listFiles().orEmpty().filter { it.name.startsWith("androidx.work.") }.forEach { it.delete() }
            jobs.schedule(
                JobInfo.Builder(JOB, job)
                    .setPeriodic(TimeUnit.DAYS.toMillis(1))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setRequiresBatteryNotLow(true)
                    .setPersisted(true)
                    .build(),
            )
        }
    }
}

fun updatePrefs(context: Context) = context.getSharedPreferences("update", Context.MODE_PRIVATE)
