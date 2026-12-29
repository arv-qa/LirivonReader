package com.arvqa.novelreader.about

import android.content.Intent
import android.net.Uri
import android.os.Build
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import com.arvqa.novelreader.R
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.feedback.feedbackUrl
import com.arvqa.novelreader.incognito.LocalMode
import com.arvqa.novelreader.settings.Settings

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

/** The line of both sections' menus that opens Reading stats. */
@Composable
fun StatsItem(close: () -> Unit, onStats: () -> Unit) {
    DropdownMenuItem(
        text = { Text("Reading stats") },
        onClick = {
            close()
            onStats()
        },
    )
}

/** The line of both sections' menus that opens Storage and backups. */
@Composable
fun StorageItem(close: () -> Unit, onStorage: () -> Unit) {
    DropdownMenuItem(
        text = { Text("Storage and backups") },
        onClick = {
            close()
            onStorage()
        },
    )
}

/** [AppMenu] with Reading stats, Storage and backups and Full screen, after what [first] adds. */
@Composable
fun ShelfMenu(settings: Settings, onStats: () -> Unit, onStorage: () -> Unit, onAbout: () -> Unit, first: @Composable (close: () -> Unit) -> Unit) {
    AppMenu(onAbout) { close ->
        first(close)
        StatsItem(close, onStats)
        StorageItem(close, onStorage)
        DropdownMenuItem(
            text = { Text(if (settings.fullScreen) "Exit full screen" else "Full screen") },
            onClick = {
                close()
                settings.fullScreen = !settings.fullScreen
            },
        )
    }
}
