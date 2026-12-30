package com.arvqa.novelreader.books

import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.data.BookCategory
import com.arvqa.novelreader.library.ReadingStatus
import com.arvqa.novelreader.library.SelectionBar
import com.arvqa.novelreader.library.SelectionTick
import com.arvqa.novelreader.library.matches
import com.arvqa.novelreader.library.percentText
import com.arvqa.novelreader.library.searchWords
import com.arvqa.novelreader.library.toggled
import com.arvqa.novelreader.settings.Settings
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The books, or [comics], that match [query], [status] and the category with id [picked], with [all]
 * null until they have loaded. While the reader is selecting, [selected] has the ids, a tap selects more and a bar removes them.
 */
@Composable
internal fun BooksList(
    all: List<Book>?,
    comics: Boolean,
    categories: List<BookCategory>,
    library: BookLibrary,
    settings: Settings,
    query: String,
    status: ReadingStatus?,
    picked: Long?,
    selected: Set<Long>?,
    onSelect: (Set<Long>?) -> Unit,
    onOpen: (Book) -> Unit,
) {
    val links by remember { library.shelf.categoryLinks() }.collectAsState(emptyList())
    var organising by remember { mutableStateOf(emptySet<Long>()) }
    var renaming by remember { mutableStateOf<Book?>(null) }
    val words = searchWords(query)
    val books = sorted(chosen(all.orEmpty(), links, status, picked).filter { matches(words, it.title, it.author, it.series) }, settings.bookSort)
    val groups = grouped(books, settings.bookGroup)
    val everything = query.isBlank() && status == null && picked == null
    val last = lastRead(all.orEmpty())
    val toggle = { book: Book -> onSelect(selected.toggled(book.id)) }
    val locate = rememberLocate(library)
    val onTap = if (selected != null) toggle else onOpen

    Column {
        if (selected != null) {
            val chosen = books.filter { it.id in selected }
            SelectionBar(
                chosen.size, if (comics) "comic" else "book", lostWith(chosen),
                onAll = { onSelect(books.map { it.id }.toSet()) },
                onRemove = {
                    chosen.forEach(library::remove)
                    onSelect(null)
                },
                onClose = { onSelect(null) },
            ) {
                BookMenu(
                    chosen, library,
                    onOrganise = { organising = chosen.map { it.id }.toSet() },
                    onRename = { renaming = it },
                    onLocate = locate,
                    onDone = { onSelect(null) },
                )
            }
        }
        if (all != null && books.isEmpty()) {
            Text(
                when {
                    !everything -> if (comics) "No comics match." else "No books match."
                    comics -> "Tap + to choose comics on your phone (CBZ), which stay where they are. A folder with a file for each chapter is added as one comic."
                    else -> "Tap + to choose books on your phone (EPUB, PDF, Kindle, MOBI or FB2), which stay where they are, or to paste a link to one. Comics (CBZ) go to Comics, in the menu."
                },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(32.dp),
            )
        }
        LazyVerticalGrid(
            columns = if (settings.booksAsList) GridCells.Fixed(1) else GridCells.Adaptive(104.dp),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (last != null && everything) {
                item(key = "continue", span = { GridItemSpan(maxLineSpan) }) {
                    BookRow(last, library, onTap, onSelect = toggle, picked = selected?.contains(last.id)) { FilledTonalButton(onClick = { onOpen(last) }) { Text("Continue") } }
                }
            }
            groups.forEach { (name, inside) ->
                if (name != null && inside.isNotEmpty()) {
                    item(key = "group $name", span = { GridItemSpan(maxLineSpan) }) {
                        Text("$name · ${inside.size}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
                    }
                }
                items(inside, key = { it.id }) { book ->
                    val ticked = selected?.contains(book.id)
                    if (settings.booksAsList) {
                        BookRow(book, library, onTap, onSelect = toggle, picked = ticked) {}
                    } else {
                        BookCell(book, library, onTap, onSelect = toggle, picked = ticked)
                    }
                }
            }
        }
    }
    all?.filter { it.id in organising }?.takeIf { it.isNotEmpty() }?.let { OrganiseDialog(it, if (comics) "comics" else "books", categories, links, library, onDismiss = { organising = emptySet() }) }
    renaming?.let { NamesDialog(it, library, onDismiss = { renaming = null }) }
}

/** A book in the grid. Pressing and holding it selects it. [picked] is null unless books are being selected. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookCell(book: Book, library: BookLibrary, onOpen: (Book) -> Unit, onSelect: (Book) -> Unit, picked: Boolean?) {
    Column(Modifier.combinedClickable(onLongClick = { onSelect(book) }, onClick = { onOpen(book) })) {
        Box {
            Cover(book, library, Modifier.fillMaxWidth(), large = true)
            if (picked != null) SelectionTick(picked)
        }
        Text(book.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(percentRead(book), style = MaterialTheme.typography.bodySmall)
    }
}

/** A book in the list, with [button] at its end. Pressing and holding it selects it. [picked] is null unless books are being selected. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookRow(
    book: Book,
    library: BookLibrary,
    onOpen: (Book) -> Unit,
    onSelect: (Book) -> Unit,
    picked: Boolean?,
    button: @Composable () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().combinedClickable(onLongClick = { onSelect(book) }, onClick = { onOpen(book) }),
    ) {
        Cover(book, library, Modifier.width(56.dp))
        Column(Modifier.weight(1f)) {
            Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            listOfNotNull(book.author, seriesText(book)).joinToString(" · ").ifEmpty { null }?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(percentRead(book), style = MaterialTheme.typography.bodySmall)
        }
        if (picked == null) button() else Checkbox(picked, onCheckedChange = null)
    }
}

internal fun percentRead(book: Book) = if (book.lastReadAt == null) "Not started" else percentText(book.percent)

/** The book's cover, or its title on a plain one while there is none. A cover shown [large] is read at its full size. */
@Composable
internal fun Cover(book: Book, library: BookLibrary, modifier: Modifier, large: Boolean = false) {
    val cover by produceState<ImageBitmap?>(null, book.fingerprint) {
        value = withContext(Dispatchers.IO) { decode(library.coverOf(book), large) }
    }
    val picture = cover
    if (picture != null) {
        Image(picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.aspectRatio(COVER_SHAPE))
    } else {
        Box(modifier.aspectRatio(COVER_SHAPE).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
            Text(
                book.title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(4.dp),
            )
        }
    }
}

internal const val COVER_SHAPE = 2f / 3f

/** The widest a cover is in a list, in pixels: 56 dp on the reference phones. */
private const val LIST_COVER_WIDTH = 168

/** The picture in [cover], made smaller for a list unless it shows [large], as a cover at its full size takes four times the memory. */
internal fun decode(cover: File, large: Boolean): ImageBitmap? {
    val options = BitmapFactory.Options()
    if (!large) {
        options.inJustDecodeBounds = true
        BitmapFactory.decodeFile(cover.path, options)
        options.inJustDecodeBounds = false
        options.inSampleSize = Integer.highestOneBit(maxOf(options.outWidth / LIST_COVER_WIDTH, 1))
    }
    return BitmapFactory.decodeFile(cover.path, options)?.asImageBitmap()
}

/** What can be done with the selected [books] besides removing them, most of it only with one. Each calls [onDone] first. */
@Composable
private fun BookMenu(books: List<Book>, library: BookLibrary, onOrganise: () -> Unit, onRename: (Book) -> Unit, onLocate: (Book) -> Unit, onDone: () -> Unit) {
    DropdownMenuItem(
        text = { Text("Status and categories") },
        onClick = {
            onDone()
            onOrganise()
        },
    )
    val book = books.singleOrNull() ?: return
    DropdownMenuItem(
        text = { Text("Edit title, author and series") },
        onClick = {
            onDone()
            onRename(book)
        },
    )
    if (book.link != null) {
        DropdownMenuItem(
            text = { Text("Keep on phone") },
            trailingIcon = { Switch(checked = book.keep, onCheckedChange = null) },
            onClick = {
                onDone()
                library.setKeep(book, !book.keep)
            },
        )
    }
    DropdownMenuItem(
        text = { Text(if (book.isComicFolder) "Locate the folder" else "Locate the file") },
        onClick = {
            onDone()
            onLocate(book)
        },
    )
}
