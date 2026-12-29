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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
        checkInBackground(this) { jobFinished(params, false) }
        return true
    }

    /** Android ended the job early, so it runs it again later. */
    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        /** A newer version that [UpdateCard] tells about, once a check has found one. */
        var available by mutableStateOf<Release?>(null)
            private set

        /** Checks on a thread of its own, so nothing waits for it. Also called when the app opens. */
        fun checkInBackground(context: Context, onDone: () -> Unit = {}) {
            thread(name = "update-check") {
                try {
                    check(context)
                } catch (e: Exception) {
                    SessionLog.log("Update check failed: ${e.javaClass.simpleName}: ${e.message}", e)
                }
                onDone()
            }
        }

        /** One at a time, so the daily check and the one at opening don't both notify. */
        @Synchronized
        private fun check(context: Context) {
            val prefs = updatePrefs(context)
            available = newer(context) // Found by an earlier check, so it shows without waiting for GitHub.
            try {
                // GitHub leaves out a release it has already told about, so only ask that way once it is kept.
                latestRelease(if ("tag" in prefs) prefs.getString("etag", null) else null)?.let { (release, etag) ->
                    SessionLog.log("Update check: latest is ${release.tag}")
                    prefs.edit().putString("tag", release.tag).putString("notes", release.notes)
                        .putString("url", release.downloadUrl).putString("etag", etag).apply()
                }
            } catch (e: IOException) {
                SessionLog.log("Update check failed: ${e.javaClass.simpleName}: ${e.message}", e)
            }
            val release = newer(context)
            available = release
            // Without the permission the notice would be lost, yet count as given.
            if (release != null && prefs.getString("notified", null) != release.tag &&
                context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
            ) {
                notify(context, release)
                prefs.edit().putString("notified", release.tag).apply()
            }
        }

        /** The latest release a check has found, if it is newer than the app and not ignored. */
        private fun newer(context: Context): Release? {
            val prefs = updatePrefs(context)
            val tag = prefs.getString("tag", null) ?: return null
            val current = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
            if (!isNewer(tag, current) || prefs.getString("ignored", null) == tag) return null
            return Release(tag, prefs.getString("notes", null).orEmpty(), prefs.getString("url", null).orEmpty())
        }

        /** Says no more about [release], but does about the one after it. */
        fun ignore(context: Context, release: Release) {
            updatePrefs(context).edit().putString("ignored", release.tag).apply()
            available = null
            context.getSystemService(NotificationManager::class.java).cancel(1)
        }

        private fun notify(context: Context, release: Release) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT)
            )
            val download = PendingIntent.getActivity(
                context, 0,
                Intent(Intent.ACTION_VIEW, Uri.parse(release.downloadUrl)),
                PendingIntent.FLAG_IMMUTABLE,
            )
            val notes = plainNotes(release.notes)
            val notification = Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_reader_mode)
                .setContentTitle("Lirivon ${release.tag} is available")
                .setContentText("Tap to download")
                .setStyle(Notification.BigTextStyle().bigText("Tap to download.\n\n$notes"))
                .setContentIntent(download)
                .setAutoCancel(true)
                .build()
            manager.notify(1, notification)
        }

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
