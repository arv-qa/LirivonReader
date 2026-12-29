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
 * What the Add a novel dialog holds: the [address] typed so far, whether
 * its page is being read, and a [note] on what went
 * wrong or what to do.
 */
data class Adding(val address: String = "", val busy: Boolean = false, val note: String? = null)

/** Asks for a chapter of a novel, or, with other words, for another address of one. Closing it while the page is being read leaves the reading to finish. */
@Composable
fun AddNovelDialog(
    adding: Adding,
    onChange: (Adding) -> Unit,
    onAdd: (address: String) -> Unit,
    onDismiss: () -> Unit,
    title: String = "Add a novel",
    label: String = "Chapter address",
    help: String = "Give the address of any chapter. The novel's list has the chapters you open or download from then on, and the ones you opened before. You can also send a chapter here from Chrome: tap Share, then Lirivon.",
    action: String = "Add",
) {
    val address = pageAddress(adding.address)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = adding.address,
                    onValueChange = { onChange(adding.copy(address = it, note = null)) },
                    label = { Text(label) },
                    enabled = !adding.busy,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                if (adding.busy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Text("Reading the page.", Modifier.padding(start = 16.dp))
                    }
                } else {
                    adding.note?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Text(help, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { if (!adding.busy) Button(onClick = { address?.let(onAdd) }, enabled = address != null) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (adding.busy) "Hide" else "Cancel") } },
    )
}
