package com.arvqa.novelreader.backup

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.storage.AppFolder
import com.arvqa.novelreader.storage.BackupFolder
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val EVERY_MILLIS = 15 * 60 * 1000L
private const val LOOKED = "looked_for_backup"
private const val FAILED = "failed_at"
private const val FULL = "failed_as_full"
private const val BY_HAND = "by_hand_at"

/** The newest automatic backup, made [at], and when one [failedAt] after it, if so, and whether that was because the phone was [full]. */
class LastBackup(val at: LocalDateTime?, val failedAt: LocalDateTime?, val full: Boolean)

/**
 * Saves a backup by itself when the reader leaves the app, on the phone and in the [cloud]
 * file if there is one, and restores the newest one on the phone into a new installation. An installation with anything in its library is never restored
 * into, so an update keeps what is there.
 */
class AutoBackup(private val context: Context, private val database: AppDatabase, private val settings: Settings, appFolder: AppFolder, private val cloud: CloudBackup) {
    private val folder = BackupFolder { appFolder.backups }
    private val prefs = context.getSharedPreferences("auto_backup", Context.MODE_PRIVATE)
    private val scope = MainScope()
    private var savedAt = 0L

    /** Saves a backup, unless there is nothing to save or the last one is only minutes old. */
    fun save() {
        val now = System.currentTimeMillis()
        if (now - savedAt < EVERY_MILLIS || !prefs.getBoolean(LOOKED, false)) return
        savedAt = now
        scope.launch {
            try {
                if (isLibraryEmpty()) return@launch
                val text = exportBackup(database, settings)
                // Apart from the copy on the phone, so neither waits for the other or fails with it.
                launch { cloud.saveIfDue(text) }
                withContext(Dispatchers.IO) { folder.save(text) }
                prefs.edit().remove(FAILED).apply()
                SessionLog.log("Automatic backup saved, ${text.length / 1024} KB")
            } catch (e: Exception) {
                savedAt = 0
                val full = withContext(Dispatchers.IO) { folder.isFull() }
                prefs.edit().putLong(FAILED, now).putBoolean(FULL, full).apply()
                SessionLog.log("Automatic backup failed: ${e.javaClass.simpleName}", e)
            }
        }
    }

    suspend fun last(): LastBackup = withContext(Dispatchers.IO) { LastBackup(folder.lastAt(), timeOf(FAILED), prefs.getBoolean(FULL, false)) }

    /** When the reader last saved a backup of their own, or null. */
    val byHandAt: LocalDateTime? get() = timeOf(BY_HAND)

    /** The reader has just saved a backup of their own. */
    fun savedByHand() = prefs.edit().putLong(BY_HAND, System.currentTimeMillis()).apply()

    private fun timeOf(key: String): LocalDateTime? =
        prefs.getLong(key, 0).takeIf { it > 0 }?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault()) }

    /** The first time the app opens, restores the newest backup in its folder. True when it did. */
    suspend fun restoreOnFirstRun(): Boolean {
        if (prefs.getBoolean(LOOKED, false)) return false
        val restored = isLibraryEmpty() && restore()
        prefs.edit().putBoolean(LOOKED, true).apply()
        return restored
    }

    /** Restores the newest backup that can be read. */
    private suspend fun restore(): Boolean {
        val files = withContext(Dispatchers.IO) { folder.files() }
        SessionLog.log("Backups found: ${files.size}")
        return files.any { file ->
            try {
                importBackup(database, settings, withContext(Dispatchers.IO) { file.readText() })
                SessionLog.log("Backup restored")
                true
            } catch (e: Exception) {
                SessionLog.log("Backup not restored: ${e.javaClass.simpleName}", e)
                false
            }
        }
    }

    private suspend fun isLibraryEmpty() = database.chapterProgress().all().isEmpty() &&
        database.bookmarks().all().first().isEmpty() &&
        database.history().all().first().isEmpty() &&
        withContext(Dispatchers.IO) { database.offline().shelved() }.isEmpty() &&
        database.books().all().first().isEmpty()
}

/** Restores a backup the first time the app opens after a new installation. */
@Composable
fun RestoreBackup(backups: AutoBackup) {
    val context = LocalContext.current
    LaunchedEffect(backups) {
        if (backups.restoreOnFirstRun()) Toast.makeText(context, "Backup restored", Toast.LENGTH_LONG).show()
    }
}
