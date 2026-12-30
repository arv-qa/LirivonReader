package com.arvqa.novelreader.books

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.data.BookCategory
import com.arvqa.novelreader.data.BookCategoryLink
import com.arvqa.novelreader.library.Options
import com.arvqa.novelreader.library.ReadingStatus
import com.arvqa.novelreader.stats.readItem

/** The [books] with [status] that are in the category with id [category]. Null means any. */
internal fun chosen(books: List<Book>, links: List<BookCategoryLink>, status: ReadingStatus?, category: Long?): List<Book> {
    val inCategory = links.filter { it.categoryId == category }.map { it.bookId }.toSet()
    return books.filter { (status == null || ReadingStatus.from(it.status) == status) && (category == null || it.id in inCategory) }
}

/** What removing [books] from the library loses. A book added by a link has a copy of its own, which goes too. */
internal fun lostWith(books: List<Book>): String {
    val one = books.singleOrNull() ?: return "Your places, bookmarks and highlights in them are lost. " + when {
        books.all { it.link == null } -> "The files themselves are not deleted."
        books.all { it.link != null } -> "The downloaded copies are deleted."
        else -> "Downloaded copies are deleted, but files you added from your phone are not."
    }
    return "Your place, bookmarks and highlights in it are lost. " + when {
        one.link != null -> "The downloaded copy is deleted."
        one.isComicFolder -> "The files themselves are not deleted."
        else -> "The file itself is not deleted."
    }
}

/** Whether all of [books] are in the category with id [category], or none, or only some. */
internal fun inCategory(books: List<Book>, links: List<BookCategoryLink>, category: Long): ToggleableState {
    val ids = links.filter { it.categoryId == category }.map { it.bookId }.toSet()
    return when (books.count { it.id in ids }) {
        0 -> ToggleableState.Off
        books.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
}

/** The reading status and the categories of [books], which are called [noun] when there are several. A change is made to all of them. */
@Composable
fun OrganiseDialog(books: List<Book>, noun: String, categories: List<BookCategory>, links: List<BookCategoryLink>, library: BookLibrary, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(books.singleOrNull()?.title ?: "${books.size} $noun", maxLines = 2) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                // None is ticked while the books differ.
                val status = books.map { ReadingStatus.from(it.status) }.distinct().singleOrNull()
                Options<ReadingStatus?>("Status", ReadingStatus.entries, status, { picked ->
                    library.edit { books.forEach { dao.setStatus(it.id, picked!!.name) } }
                    if (picked == ReadingStatus.Completed) books.forEach { library.stats.finish(it.readItem(), it.fingerprint, whole = true) }
                }) { it!!.label }
                Text("Categories", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                categories.forEach { category ->
                    val state = inCategory(books, links, category.id)
                    fun change() = library.edit { books.forEach { if (state == ToggleableState.On) shelf.unlink(it.id, category.id) else shelf.link(BookCategoryLink(it.id, category.id)) } }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { change() },
                    ) {
                        TriStateCheckbox(state, onClick = ::change)
                        Text(category.name, Modifier.weight(1f))
                        if (state == ToggleableState.Indeterminate) Text("Some of them", style = MaterialTheme.typography.bodySmall)
                    }
                }
                NewCategory(library)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

/** Changes the title, author and series that the library shows for [book]. */
@Composable
fun NamesDialog(book: Book, library: BookLibrary, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(book.title) }
    var author by remember { mutableStateOf(book.author.orEmpty()) }
    var series by remember { mutableStateOf(book.series.orEmpty()) }
    var number by remember { mutableStateOf(book.seriesNumber?.let(::numberText).orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit title, author and series") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") })
                OutlinedTextField(value = author, onValueChange = { author = it }, label = { Text("Author") }, singleLine = true)
                OutlinedTextField(value = series, onValueChange = { series = it }, label = { Text("Series") }, singleLine = true)
                if (series.isNotBlank()) {
                    OutlinedTextField(
                        value = number,
                        onValueChange = { number = it },
                        label = { Text("Number in the series") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
                Text("Only changes the name in your library, not the file.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    library.edit {
                        dao.setNames(book.id, title.trim(), author.trim().ifEmpty { null })
                        // Some keyboards write 2.5 with a comma.
                        dao.setSeries(book.id, series.trim(), if (series.isBlank()) null else number.trim().replace(',', '.').toDoubleOrNull())
                    }
                    onDismiss()
                },
                enabled = title.isNotBlank(),
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Renames, deletes and adds categories. */
@Composable
fun CategoriesDialog(categories: List<BookCategory>, library: BookLibrary, onDismiss: () -> Unit) {
    var renaming by remember { mutableStateOf<Long?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Categories") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                categories.forEach { category ->
                    if (renaming == category.id) {
                        NameField(category.name, "Rename") { name ->
                            library.edit { shelf.renameCategory(category.id, name) }
                            renaming = null
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(category.name, modifier = Modifier.weight(1f))
                            TextButton(onClick = { renaming = category.id }) { Text("Rename") }
                            // The books stay in the library.
                            IconButton(onClick = { library.edit { shelf.deleteCategory(category.id) } }) {
                                Icon(painterResource(R.drawable.ic_close), contentDescription = "Delete ${category.name}")
                            }
                        }
                    }
                }
                NewCategory(library)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun NewCategory(library: BookLibrary) {
    NameField("", "Add") { name -> library.edit { shelf.addCategory(BookCategory(name = name)) } }
}

/** A field for a category's name, with a button named [action], which empties it. */
@Composable
private fun NameField(start: String, action: String, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(start) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Category name") }, singleLine = true, modifier = Modifier.weight(1f))
        TextButton(
            onClick = {
                onDone(name.trim())
                name = ""
            },
            enabled = name.isNotBlank(),
        ) { Text(action) }
    }
}
