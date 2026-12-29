package com.arvqa.novelreader.backup

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.settings.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

/** How long a copy in the cloud lasts. Each one is the whole library again to upload. */
private const val CLOUD_EVERY_MILLIS = 4 * 60 * 60 * 1000L

/** The file that the backups go to. [savedAt] is when it was last written, and [failed] says that a later try didn't work. */
data class CloudFile(val uri: Uri, val name: String, val savedAt: Long, val failed: Boolean)

/**
 * One backup file that the reader placed with Android's file picker, such as in Google Drive,
 * and that an automatic backup replaces every few hours. The cloud's own app uploads it, so there is no
 * account here, and nothing says whether the upload is done.
 */
class CloudBackup(private val context: Context, private val database: AppDatabase, private val settings: Settings) {
    private val prefs = context.getSharedPreferences("cloud_backup", Context.MODE_PRIVATE)
    private val resolver = context.contentResolver
    private val scope = MainScope()

    /** Null while the reader has not chosen one. */
    var file by mutableStateOf(load())
        private set

    var busy by mutableStateOf(false)
        private set

    /** Starts to keep the file at [uri] updated, then calls [done] with what to tell the reader. */
    fun choose(uri: Uri, done: (String) -> Unit) = work {
        done(
            try {
                if (connect(uri)) "Backup restored. This file is kept updated from now on." else "Cloud backup is on"
            } catch (e: IllegalArgumentException) {
                SessionLog.log("Cloud backup refused: ${e.message}")
                e.message.orEmpty()
            } catch (e: SecurityException) {
                SessionLog.log("Cloud backup not allowed: ${e.message}", e)
                "This place doesn't let Lirivon keep a file updated. Try another one."
            } catch (e: Exception) {
                SessionLog.log("Cloud backup not turned on: ${e.javaClass.simpleName}: ${e.message}", e)
                "Couldn't use this file: ${e.message}"
            },
        )
    }

    /** Replaces the file now. */
    fun update() = work { save(exportBackup(database, settings)) }

    /** Leaves the file where it is, and stops updating it. */
    fun turnOff() {
        file?.let { release(it.uri) }
        store(null)
    }

    /**
     * Restores the backup already in the file at [uri], if any, before the file is written for the
     * first time, so a new installation never replaces a full backup with an empty one. True when it
     * restored one. Throws, with the file left as it was, when it holds something else or can't be read.
     */
    internal suspend fun connect(uri: Uri): Boolean {
        resolver.takePersistableUriPermission(uri, READ_WRITE)
        val before = file
        try {
            val there = withContext(Dispatchers.IO) { resolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } }
            if (there.isNotBlank()) importBackup(database, settings, there)
            val text = exportBackup(database, settings)
            withContext(Dispatchers.IO) { writeBackup(resolver, uri, text) }
            store(CloudFile(uri, withContext(Dispatchers.IO) { nameOf(uri) }, System.currentTimeMillis(), failed = false))
            if (before != null && before.uri != uri) release(before.uri)
            return there.isNotBlank()
        } catch (e: Exception) {
            if (before?.uri != uri) release(uri)
            throw e
        }
    }

    /** Replaces the chosen file with the automatic backup [text], unless that was done in the last few hours. After a failure it is tried each time. */
    internal suspend fun saveIfDue(text: String) {
        val to = file ?: return
        if (to.failed || System.currentTimeMillis() - to.savedAt !in 0 until CLOUD_EVERY_MILLIS) save(text)
    }

    /** Replaces the chosen file, if there is one, with the backup [text]. */
    internal suspend fun save(text: String) {
        val to = file ?: return
        val failed = try {
            withContext(Dispatchers.IO) { writeBackup(resolver, to.uri, text) }
            SessionLog.log("Cloud backup saved")
            false
        } catch (e: Exception) {
            SessionLog.log("Cloud backup failed: ${e.javaClass.simpleName}: ${e.message}", e)
            true
        }
        // The reader may have turned it off or chosen another file meanwhile.
        if (file?.uri == to.uri) store(to.copy(savedAt = if (failed) to.savedAt else System.currentTimeMillis(), failed = failed))
    }

    private fun work(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } finally {
                busy = false
            }
        }
    }

    /** Android's own backup can bring the choice to a new phone, but not the access to the file. */
    private fun load(): CloudFile? {
        val uri = Uri.parse(prefs.getString("uri", null) ?: return null)
        val allowed = resolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
        return CloudFile(uri, prefs.getString("name", null).orEmpty(), prefs.getLong("saved_at", 0), prefs.getBoolean("failed", false) || !allowed)
    }

    private fun store(new: CloudFile?) {
        file = new
        val edit = prefs.edit().clear()
        if (new != null) edit.putString("uri", new.uri.toString()).putString("name", new.name).putLong("saved_at", new.savedAt).putBoolean("failed", new.failed)
        edit.apply()
    }

    private fun release(uri: Uri) {
        try {
            resolver.releasePersistableUriPermission(uri, READ_WRITE)
        } catch (e: SecurityException) {
            // It was taken back already.
        }
    }

    private fun nameOf(uri: Uri): String =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Backup file"
}

/** Replaces what is in the file at [uri] with [text]. A first save to Google Drive takes "wt"; it is reported to refuse that for a file with something in it, and to take "rwt". */
private fun writeBackup(resolver: ContentResolver, uri: Uri, text: String) {
    val stream = try {
        resolver.openOutputStream(uri, "wt")
    } catch (e: Exception) {
        resolver.openOutputStream(uri, "rwt")
    }
    stream!!.bufferedWriter().use { it.write(text) }
}
