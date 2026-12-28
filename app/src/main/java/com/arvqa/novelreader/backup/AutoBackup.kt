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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val EVERY_MILLIS = 15 * 60 * 1000L
private const val LOOKED = "looked_for_backup"

/**
 * Saves a backup by itself when the reader leaves the app, and restores the newest one
 * into a new installation. An installation with anything in its library is never restored
 * into, so an update keeps what is there.
 */
class AutoBackup(private val context: Context, private val database: AppDatabase, private val settings: Settings, appFolder: AppFolder) {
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
                withContext(Dispatchers.IO) { folder.save(text) }
                SessionLog.log("Automatic backup saved, ${text.length / 1024} KB")
            } catch (e: Exception) {
                savedAt = 0
                SessionLog.log("Automatic backup failed: ${e.javaClass.simpleName}", e)
            }
        }
    }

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
