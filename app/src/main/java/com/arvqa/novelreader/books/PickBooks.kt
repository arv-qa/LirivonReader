package com.arvqa.novelreader.books

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.data.Book
import kotlinx.coroutines.launch

/** Asks the reader for the file of a book, or for the folder of a comic that is one, and points the book at it. Calls [onDone] after. */
@Composable
internal fun rememberLocate(library: BookLibrary, onDone: () -> Unit = {}): (Book) -> Unit {
    var locating by remember { mutableStateOf<Book?>(null) }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        locating?.let { if (uri != null) library.locate(it, uri) }
        onDone()
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        locating?.let { if (tree != null) library.locateFolder(it, tree) }
        onDone()
    }
    return { book ->
        locating = book
        if (book.isComicFolder) folder.launch(null) else file.launch(PICKED_TYPES)
    }
}

/** Some file apps don't know the types of books and list the files as plain data, ZIP or XML. */
private val PICKED_TYPES = (BOOK_TYPES + listOf("application/octet-stream", "application/zip", "text/xml", "application/xml", "application/vnd.palm")).toTypedArray()

@Composable
internal fun AddButton(library: BookLibrary) {
    var open by remember { mutableStateOf(false) }
    var linking by remember { mutableStateOf(false) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) library.add(it) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(library::addFolder) }
    Box {
        IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_add), contentDescription = "Add books") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Files") },
                onClick = {
                    open = false
                    files.launch(PICKED_TYPES)
                },
            )
            DropdownMenuItem(
                // Android limits how many files an app can keep access to. A folder counts as one.
                text = { Text("Folder (best for many books)") },
                onClick = {
                    open = false
                    folder.launch(null)
                },
            )
            DropdownMenuItem(
                text = { Text("Link") },
                onClick = {
                    open = false
                    linking = true
                },
            )
        }
    }
    if (linking) LinkDialog(onAdd = library::addLink, onDismiss = { linking = false })
}

@Composable
private fun LinkDialog(onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val link = linkIn(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a book by link") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = text, onValueChange = { text = it }, placeholder = { Text("Paste the link") }, singleLine = true)
                Text(
                    "The address of a book's file, or its share link from Google Drive, Dropbox or OneDrive. Share it with “Anyone with the link” first.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    link?.let(onAdd)
                },
                enabled = link != null,
            ) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
