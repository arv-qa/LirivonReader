package com.arvqa.novelreader.backup

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.appearance.LocalDateTimeFormats
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** The card that turns [cloud] on and off and says how it is doing. Not for incognito mode, which has no automatic backup. */
@Composable
fun CloudBackupRows(cloud: CloudBackup, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val chosen = { message: String -> Toast.makeText(context, message, Toast.LENGTH_LONG).show() }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let { cloud.choose(it, chosen) } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { cloud.choose(it, chosen) } }
    val pick = { open.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
    val file = cloud.file

    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (file?.failed == true) "Cloud backup failed" else "Cloud backup", style = MaterialTheme.typography.titleMedium)
            Text(
                when {
                    cloud.busy -> "Working…"
                    file == null -> "Keep a backup file in your own cloud, such as Google Drive, in case you lose the phone. " +
                        "Lirivon updates it every few hours as you use the app."
                    file.failed -> "${file.name} couldn't be updated.${lastSaved(file)} Try again, or choose the file again."
                    else -> "${file.name}.${lastSaved(file)} Your cloud's app uploads it."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            if (file == null) {
                Text(
                    "The file isn't encrypted, and lists what you read. Use a different file for each phone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (file == null) {
                    Button(onClick = { create.launch("Lirivon-cloud-backup.json") }, Modifier.weight(1f), enabled = !cloud.busy) { Text("New file") }
                    OutlinedButton(onClick = pick, Modifier.weight(1f), enabled = !cloud.busy) { Text("Existing file") }
                } else {
                    Button(onClick = cloud::update, Modifier.weight(1f), enabled = !cloud.busy) { Text(if (file.failed) "Try again" else "Update now") }
                    if (file.failed) {
                        OutlinedButton(onClick = pick, Modifier.weight(1f), enabled = !cloud.busy) { Text("Choose file") }
                    } else {
                        OutlinedButton(onClick = cloud::turnOff, Modifier.weight(1f), enabled = !cloud.busy) { Text("Turn off") }
                    }
                }
            }
            if (file?.failed == true) TextButton(onClick = cloud::turnOff, enabled = !cloud.busy) { Text("Turn off") }
        }
    }
}

@Composable
private fun lastSaved(file: CloudFile) =
    if (file.savedAt == 0L) "" else " Last updated: ${LocalDateTimeFormats.current.dateAndTime(LocalDateTime.ofInstant(Instant.ofEpochMilli(file.savedAt), ZoneId.systemDefault()))}."
