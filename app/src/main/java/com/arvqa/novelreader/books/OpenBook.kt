package com.arvqa.novelreader.books

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.stats.ReadItem
import com.arvqa.novelreader.stats.ReadingNow
import com.arvqa.novelreader.stats.readItem
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication

/** An opened book and where to start in it. */
private sealed interface Reading {
    class Text(val item: ReadItem, val book: Publication, val start: Locator?) : Reading

    class Pages(val item: ReadItem, val book: PageBook, val start: Locator?) : Reading

    class Chapters(val item: ReadItem, val comic: ComicFolder, val start: Locator?) : Reading
}

/** Opens the book [id] over the library, at [place] or where the reader stopped, and shows its pages, or says why it can't. */
@Composable
internal fun OpenBook(id: Long, place: String?, library: BookLibrary, settings: Settings, onLink: (String) -> Unit, onClose: () -> Unit, modifier: Modifier) {
    var reading by remember(id) { mutableStateOf<Reading?>(null) }
    var missing by remember(id) { mutableStateOf<Book?>(null) }
    var failure by remember(id) { mutableStateOf<String?>(null) }
    // The link of a book that couldn't be downloaded again, to try as a web page.
    var link by remember(id) { mutableStateOf<String?>(null) }
    // The password that opening waits for, and whether the one before was wrong.
    var password by remember(id) { mutableStateOf<CompletableDeferred<String>?>(null) }
    var wrong by remember(id) { mutableStateOf(false) }
    // How a comic is read, or null for other books.
    var direction by remember(id) { mutableStateOf<ComicDirection?>(null) }
    fun changeDirection(to: ComicDirection) {
        direction = to
        library.edit { dao.setDirection(id, to.name) }
    }
    val locate = rememberLocate(library, onDone = onClose)

    LaunchedEffect(id) {
        var book = library.dao.get(id) ?: return@LaunchedEffect onClose()
        if (!withContext(Dispatchers.IO) { library.isReadable(book) }) {
            if (book.link == null) {
                missing = book
                return@LaunchedEffect
            }
            library.fetchAgain(book)?.let { reason ->
                link = book.link
                failure = reason
                return@LaunchedEffect
            }
            book = library.dao.get(id) ?: return@LaunchedEffect onClose()
        }
        val start = System.currentTimeMillis()
        var opened = library.open(book, password = null)
        while (opened is OpenResult.NeedsPassword) {
            val answer = CompletableDeferred<String>().also { password = it }
            val given = answer.await()
            password = null
            opened = library.open(book, given)
            wrong = true
        }
        SessionLog.log("Book: ${(opened as? OpenResult.Failed)?.reason ?: "opened"} in ${System.currentTimeMillis() - start} ms")
        when (val result = opened) {
            is OpenResult.Opened -> reading = Reading.Text(
                book.readItem(),
                result.book,
                // The file may have changed since, and lost the chapter.
                (place ?: book.place)?.let(::placeFrom)?.takeIf { result.book.linkWithHref(it.href) != null },
            )
            is OpenResult.Pages -> {
                if (result.book is ComicBook) direction = ComicDirection.from(book.direction)
                reading = Reading.Pages(book.readItem(), result.book, (place ?: book.place)?.let(::placeFrom))
            }
            is OpenResult.Chapters -> {
                direction = ComicDirection.from(book.direction)
                reading = Reading.Chapters(book.readItem(), result.comic, (place ?: book.place)?.let(::placeFrom))
            }
            is OpenResult.NeedsPassword -> Unit
            is OpenResult.Failed -> failure = result.reason
        }
    }

    val current = reading
    val item = when (current) {
        null -> null
        is Reading.Text -> current.item
        is Reading.Pages -> current.item
        is Reading.Chapters -> current.item
    }
    ReadingNow(library.stats, item)
    if (current is Reading.Pages) {
        DisposableEffect(current) {
            onDispose { current.book.close() }
        }
        PagesReaderScreen(id, current.item, current.book, current.start, library, settings, onClose = onClose, modifier = modifier, direction = direction, onDirection = ::changeDirection)
        return
    }
    if (current is Reading.Chapters) {
        ChaptersScreen(id, current, library, settings, direction, ::changeDirection, onClose, modifier)
        return
    }
    if (current is Reading.Text) {
        DisposableEffect(current) {
            onDispose { current.book.close() }
        }
        BookReaderScreen(
            id, current.item, current.book, current.start, library, settings,
            onLink = onLink,
            onClose = onClose,
            modifier = modifier,
        )
        return
    }
    BackHandler(onBack = onClose)
    Surface(modifier.fillMaxSize()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            CircularProgressIndicator()
            library.progress?.let { Text(it, modifier = Modifier.padding(16.dp)) }
        }
    }
    password?.let { PasswordDialog(wrong, onOpen = it::complete, onDismiss = onClose) }
    missing?.let { book ->
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(if (book.isComicFolder) "Folder not found" else "File not found") },
            text = { Text("The ${if (book.isComicFolder) "folder" else "file"} for “${book.title}” was moved or deleted. Choose it again to go on reading. Your place is kept.") },
            confirmButton = { TextButton(onClick = { locate(book) }) { Text("Locate") } },
            dismissButton = { TextButton(onClick = onClose) { Text("Close") } },
        )
    }
    failure?.let { reason ->
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text("Can't open the book") },
            text = { Text(reason) },
            confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
            dismissButton = {
                link?.let {
                    TextButton(onClick = {
                        onClose()
                        onLink(it)
                    }) { Text("Open the page") }
                }
            },
        )
    }
}

/** A comic with a file for each chapter, a chapter at a time. */
@Composable
private fun ChaptersScreen(
    id: Long,
    reading: Reading.Chapters,
    library: BookLibrary,
    settings: Settings,
    direction: ComicDirection?,
    onDirection: (ComicDirection) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier,
) {
    val chapters = reading.comic.chapters
    var start by remember(reading) { mutableStateOf(reading.start) }
    val index = start?.let { chapterAt(it, chapters) } ?: 0
    val opened by produceState<Pair<Int, PageBook>?>(null, reading, index) {
        val book = reading.comic.open(index)
        value = index to book
        awaitDispose { book.close() }
    }
    // Not the chapter before, while this one opens.
    val pages = opened?.takeIf { it.first == index }?.second
    if (pages == null) {
        BackHandler(onBack = onClose)
        Surface(modifier.fillMaxSize(), color = Color.Black) {}
        return
    }
    val part = OpenChapter(chapters[index], chapters, open = { start = it })
    // Another chapter is another book to the screen.
    key(pages) {
        PagesReaderScreen(id, reading.item, pages, start, library, settings, onClose, modifier, direction, onDirection, part)
    }
}

/** Asks for the password of a book, which isn't kept. It says so when the one before was [wrong]. */
@Composable
private fun PasswordDialog(wrong: Boolean, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (wrong) "Wrong password" else "This book has a password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (wrong) "The book can't be opened with that password. Try again, or close it." else "Enter it to open the book.")
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onOpen(text) }, enabled = text.isNotEmpty()) { Text("Open") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
