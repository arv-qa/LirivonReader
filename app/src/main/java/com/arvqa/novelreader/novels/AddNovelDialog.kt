package com.arvqa.novelreader.novels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/**
 * What the Add a novel dialog holds: the [address] typed so far, the [chapterUrl] the reader is
 * in when the novel is added from one, whether its list is being read, and a [note] on what went
 * wrong or what to do.
 */
data class Adding(val address: String = "", val chapterUrl: String? = null, val busy: Boolean = false, val note: String? = null)

/** Asks for a novel's index. Closing it while the list is being read leaves the reading to finish. */
@Composable
fun AddNovelDialog(adding: Adding, onChange: (Adding) -> Unit, onAdd: (address: String) -> Unit, onDismiss: () -> Unit) {
    val address = indexAddress(adding.address)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a novel") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = adding.address,
                    onValueChange = { onChange(adding.copy(address = it, note = null)) },
                    label = { Text("Index address") },
                    enabled = !adding.busy,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                if (adding.busy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Text("Reading the chapter list. A long one can take a few minutes.", Modifier.padding(start = 16.dp))
                    }
                } else {
                    adding.note?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Text(
                        "The index is the page that lists the novel's chapters. A chapter works too: without an index, the list grows from it as you read. You can also send it here from Chrome: tap Share, then NovelReader.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text("Chapters are listed, not downloaded.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { if (!adding.busy) Button(onClick = { address?.let(onAdd) }, enabled = address != null) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (adding.busy) "Hide" else "Cancel") } },
    )
}
