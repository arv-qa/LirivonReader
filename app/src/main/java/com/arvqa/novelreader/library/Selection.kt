package com.arvqa.novelreader.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R

/** This selection with [item] in it, or without it when it was. Null, for not selecting yet, starts one. */
internal fun <T> Set<T>?.toggled(item: T): Set<T> = if (this == null) setOf(item) else if (item in this) this - item else this + item

/**
 * The top bar while [count] books or novels are selected, in the place of the usual one.
 * [onRemove] is called once the reader agrees to lose what [lost] says. Back closes it too.
 * [menu] is what else can be done with the ones selected, behind a three-dot button.
 */
@Composable
internal fun SelectionBar(
    count: Int,
    noun: String,
    lost: String,
    onAll: () -> Unit,
    onRemove: () -> Unit,
    onClose: () -> Unit,
    menu: @Composable () -> Unit,
) {
    var removing by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    BackHandler(onBack = onClose)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(64.dp).padding(horizontal = 4.dp)) {
        IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_close), contentDescription = "Stop selecting") }
        Text(
            if (count == 0) "Select ${noun}s" else "$count selected",
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 4.dp),
        )
        TextButton(onClick = onAll) { Text("Select all") }
        IconButton(onClick = { removing = true }, enabled = count > 0) {
            Icon(painterResource(R.drawable.ic_delete), contentDescription = "Remove the selected ${noun}s")
        }
        if (count > 0) {
            Box {
                IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "More for the selected ${noun}s") }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) { menu() }
            }
        }
    }
    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text(if (count == 1) "Remove 1 $noun?" else "Remove $count ${noun}s?") },
            text = { Text(lost) },
            confirmButton = {
                TextButton(onClick = {
                    removing = false
                    onRemove()
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = false }) { Text("Cancel") } },
        )
    }
}
