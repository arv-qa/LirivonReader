package com.arvqa.novelreader.storage

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.backup.AutoBackup
import com.arvqa.novelreader.backup.CloudBackup
import com.arvqa.novelreader.backup.CloudBackupRows
import com.arvqa.novelreader.backup.LastBackup
import com.arvqa.novelreader.backup.exportBackup
import com.arvqa.novelreader.backup.importBackup
import com.arvqa.novelreader.backup.writeBackup
import com.arvqa.novelreader.books.BookLibrary
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.incognito.IncognitoMark
import com.arvqa.novelreader.incognito.LocalMode
import com.arvqa.novelreader.offline.megabytes
import com.arvqa.novelreader.settings.Settings
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the files in [AppFolder] take up, in bytes. [temporary] are copies of books that can be made or downloaded again. */
private class Used(val chapters: Long, val books: Long, val temporary: Long, val others: Long)

/** Where the app's files are, how much room they take, and the backups: when the last was made, and making and restoring one. */
@Composable
fun StorageScreen(folder: AppFolder, backups: AutoBackup, cloud: CloudBackup, database: AppDatabase, settings: Settings, library: BookLibrary, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val incognito = LocalMode.current.incognito
    val place by produceState<Place?>(null) { value = withContext(Dispatchers.IO) { folder.place } }
    val last by produceState<LastBackup?>(null) { if (!incognito) value = backups.last() }
    val used by produceState<Used?>(null) {
        value = withContext(Dispatchers.IO) {
            Used(
                chapters = sizeOf(folder.novels, folder.savedChapters),
                books = sizeOf(folder.keptBooks),
                temporary = sizeOf(folder.cachedBooks, library.convertedBooks),
                others = if (incognito) 0 else sizeOf(folder.backups, folder.logs),
            )
        }
    }

    Surface(modifier.fillMaxSize()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                }
                IncognitoMark(Modifier.padding(end = 8.dp))
                Text("Storage and backups", style = MaterialTheme.typography.titleLarge)
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
                if (incognito) {
                    Warning("Uninstalling deletes this library", "Nothing here is backed up by itself. Save a backup to keep your novels, books and places.")
                } else if (!folder.hasAccess) {
                    val allow = rememberAllowAccess(folder)
                    Warning(
                        if (folder.lost) "Lirivon can't reach its folder" else "Uninstalling deletes your files",
                        if (folder.lost) LOST_ACCESS else "Lirivon has no access to its own folder, so Android deletes your chapters and automatic backups with the app.",
                    ) {
                        Button(onClick = allow, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text("Allow access") }
                    }
                }

                Heading("Backups")
                Card(MaterialTheme.colorScheme.surfaceContainer) {
                    if (incognito) {
                        var byHandAt by remember { mutableStateOf(backups.byHandAt) }
                        Line(R.drawable.ic_history, "Last backup", byHandAt?.let { timeText(it) } ?: "You haven't made one yet")
                        Note("The file isn't encrypted. It can be restored only in incognito mode.")
                        BackupButtons(database, settings) {
                            backups.savedByHand()
                            byHandAt = backups.byHandAt
                        }
                    } else {
                        last?.let { LastAutomatic(it) }
                        Note("Saved each time you leave the app, and kept for the last three days you used it.")
                        BackupButtons(database, settings, onSaved = {})
                    }
                }
                if (!incognito) CloudBackupRows(cloud, Modifier.padding(top = 12.dp))

                Heading("Where your files are")
                when (place) {
                    Place.Top -> Line(R.drawable.ic_offline_pin, "Lirivon folder", "At the top of your phone's storage. It stays if you uninstall the app.")
                    Place.Shared -> Line(R.drawable.ic_offline_pin, "App folder", "Android › media › com.arvqa.novelreader › Lirivon")
                    Place.Private -> Line(R.drawable.ic_offline_pin, "Private storage", "Other apps and file managers can't see it.")
                    null -> Unit
                }

                Heading("Space used")
                used?.let {
                    Space("Downloaded chapters", it.chapters)
                    if (incognito) {
                        Space("Books", it.books + it.temporary)
                    } else {
                        Space("Books kept on the phone", it.books)
                        Space("Temporary copies of books", it.temporary, "Cleared by themselves above 500 MB")
                        Space("Backups and log", it.others)
                    }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Space("Total", it.chapters + it.books + it.temporary + it.others)
                }

                if (!incognito) {
                    Heading("Incognito mode")
                    Note("Its library isn't in these backups. Uninstalling the app deletes it, unless you back it up from there.")
                }
            }
        }
    }
}

/** When the [last] automatic backup was made, or that it failed. */
@Composable
private fun LastAutomatic(last: LastBackup) {
    val failedAt = last.failedAt
    val before = last.at?.let(::timeText)
    if (failedAt != null) {
        val why = if (last.full) "The phone was out of storage." else "The backup couldn't be written."
        Line(R.drawable.ic_close, "Last automatic backup failed", "${timeText(failedAt)}. $why" + if (before == null) "" else " The one before it is from ${before.replaceFirstChar { it.lowercase() }}.")
    } else {
        Line(if (before == null) R.drawable.ic_history else R.drawable.ic_check, "Last automatic backup", before ?: "None yet")
    }
}

/** Buttons to save a backup where the reader chooses, which calls [onSaved], and to restore one. */
@Composable
private fun BackupButtons(database: AppDatabase, settings: Settings, onSaved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val incognito = LocalMode.current.incognito

    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    // The Storage Access Framework picks the file, so no storage permission is needed.
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val text = exportBackup(database, settings, incognito)
                withContext(Dispatchers.IO) {
                    writeBackup(context.contentResolver, uri, text)
                }
                onSaved()
                toast("Backup saved")
            } catch (e: Exception) {
                SessionLog.log("Backup failed: ${e.javaClass.simpleName}: ${e.message}", e)
                toast("Couldn't save the backup: ${e.message}")
            }
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                }
                importBackup(database, settings, text, incognito)
                toast("Backup restored")
            } catch (e: IllegalArgumentException) {
                SessionLog.log("Restore refused: ${e.message}")
                toast(e.message.orEmpty())
            } catch (e: Exception) {
                SessionLog.log("Restore failed: ${e.javaClass.simpleName}: ${e.message}", e)
                toast("Couldn't read the backup: ${e.message}")
            }
        }
    }
    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { backup.launch("lirivon-${if (incognito) "incognito-" else ""}backup-${LocalDate.now()}.json") }, modifier = Modifier.weight(1f)) { Text("Back up") }
        OutlinedButton(onClick = { restore.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }, modifier = Modifier.weight(1f)) { Text("Restore") }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
}

@Composable
private fun Card(color: Color, content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = color) { Column(Modifier.padding(16.dp)) { content() } }
}

@Composable
private fun Warning(title: String, text: String, button: @Composable () -> Unit = {}) {
    Card(MaterialTheme.colorScheme.errorContainer) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
        button()
    }
}

@Composable
private fun Line(icon: Int, title: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
}

/** The room that [what] takes up, with a [note] about it. */
@Composable
private fun Space(what: String, bytes: Long, note: String? = null) {
    Row(Modifier.padding(vertical = 6.dp)) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(what, style = MaterialTheme.typography.bodyLarge)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall)
        }
        Text(megabytes(bytes), style = MaterialTheme.typography.bodyLarge)
    }
}

/** How many bytes the files in [folders] have. */
internal fun sizeOf(vararg folders: File): Long = folders.sumOf { folder -> folder.walk().filter { it.isFile }.sumOf { it.length() } }

/** "Today, 9:41 AM", or with the date for a day before yesterday. */
internal fun timeText(at: LocalDateTime, today: LocalDate = LocalDate.now()): String {
    val day = when (at.toLocalDate()) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> at.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }
    return "$day, ${at.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))}"
}
