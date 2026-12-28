package com.arvqa.novelreader.about

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import com.arvqa.novelreader.R
import com.arvqa.novelreader.backup.exportBackup
import com.arvqa.novelreader.backup.importBackup
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.feedback.feedbackUrl
import com.arvqa.novelreader.incognito.LocalMode
import com.arvqa.novelreader.settings.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The three-dot button of Web Novels and of Books, with what belongs to the whole app: Send feedback (not in incognito mode), and About and updates, after [more]. */
@Composable
fun AppMenu(onAbout: () -> Unit, more: @Composable (close: () -> Unit) -> Unit = {}) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "More options")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            more { open = false }
            // Feedback is public, and carries the log.
            if (!LocalMode.current.incognito) {
                DropdownMenuItem(
                    text = { Text("Send feedback") },
                    onClick = {
                        open = false
                        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
                        val url = feedbackUrl(version, Build.VERSION.RELEASE, "${Build.MANUFACTURER} ${Build.MODEL}", "", SessionLog.lines())
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    },
                )
            }
            DropdownMenuItem(
                text = { Text("About and updates") },
                onClick = {
                    open = false
                    onAbout()
                },
            )
        }
    }
}

/** [AppMenu] with Back up, Restore and Full screen, after what [first] adds. */
@Composable
fun ShelfMenu(database: AppDatabase, settings: Settings, onAbout: () -> Unit, first: @Composable (close: () -> Unit) -> Unit) {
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
                    context.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(text) }
                }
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
    AppMenu(onAbout) { close ->
        first(close)
        DropdownMenuItem(
            text = { Text("Back up") },
            onClick = {
                close()
                backup.launch("lirivon-${if (incognito) "incognito-" else ""}backup-${java.time.LocalDate.now()}.json")
            },
        )
        DropdownMenuItem(
            text = { Text("Restore from backup") },
            onClick = {
                close()
                restore.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
            },
        )
        DropdownMenuItem(
            text = { Text(if (settings.fullScreen) "Exit full screen" else "Full screen") },
            onClick = {
                close()
                settings.fullScreen = !settings.fullScreen
            },
        )
    }
}
