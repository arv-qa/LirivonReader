package com.arvqa.novelreader.books

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.about.AppMenu
import com.arvqa.novelreader.about.StatsItem
import com.arvqa.novelreader.about.StorageItem
import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.data.BookCategory
import com.arvqa.novelreader.data.HISTORY_DAYS
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.incognito.IncognitoMark
import com.arvqa.novelreader.incognito.LocalMode
import com.arvqa.novelreader.library.ReadingStatus
import com.arvqa.novelreader.library.SelectionBar
import com.arvqa.novelreader.library.matches
import com.arvqa.novelreader.library.searchWords
import com.arvqa.novelreader.library.toggled
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.stats.ReadItem
import com.arvqa.novelreader.stats.ReadingNow
import com.arvqa.novelreader.stats.readItem
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication

/**
 * The Books section: the books in the [library], and the book being read over it.
 * [onWebNovels] opens the Web Novels section, [onLink] opens a link from a book as a
 * web page, [onStats] opens Reading stats, [onStorage] Storage and backups, and [onAbout] About and updates.
 */
@Composable
fun BooksScreen(library: BookLibrary, settings: Settings, onWebNovels: () -> Unit, onLink: (String) -> Unit, onStats: () -> Unit, onStorage: () -> Unit, onAbout: () -> Unit, modifier: Modifier = Modifier) {
    // Kept when Android closes the app, so the book is open again on return.
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    // Where to open it, for a bookmark or a day in the history, instead of where the reader stopped.
    var openAt by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(library.toOpen) {
        val id = library.toOpen ?: return@LaunchedEffect
        openAt = null
        openId = id
        library.toOpen = null
    }

    BackHandler(onBack = onWebNovels)
    LibraryScreen(
        library, settings,
        onOpen = { id, place ->
            openAt = place
            openId = id
        },
        onWebNovels = onWebNovels,
        onLink = onLink,
        onStats = onStats,
        onStorage = onStorage,
        onAbout = onAbout,
        modifier = modifier,
    )
    openId?.let { OpenBook(it, openAt, library, settings, onLink, onClose = { openId = null }, modifier = modifier) }
}

/** An opened book and where to start in it. */
private sealed interface Reading {
    class Text(val item: ReadItem, val book: Publication, val start: Locator?) : Reading

    class Pages(val item: ReadItem, val book: PageBook, val start: Locator?) : Reading

    class Chapters(val item: ReadItem, val comic: ComicFolder, val start: Locator?) : Reading
}

/** Opens the book [id] over the library, at [place] or where the reader stopped, and shows its pages, or says why it can't. */
@Composable
private fun OpenBook(id: Long, place: String?, library: BookLibrary, settings: Settings, onLink: (String) -> Unit, onClose: () -> Unit, modifier: Modifier) {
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

/** Asks the reader for the file of a book, or for the folder of a comic that is one, and points the book at it. Calls [onDone] after. */
@Composable
private fun rememberLocate(library: BookLibrary, onDone: () -> Unit = {}): (Book) -> Unit {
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

/** The parts of Books, in the order of the side menu. */
private enum class Section(val icon: Int) {
    Library(R.drawable.ic_book),
    Comics(R.drawable.ic_comics),
    History(R.drawable.ic_history),
    Bookmarks(R.drawable.ic_bookmark),
}

@Composable
private fun LibraryScreen(library: BookLibrary, settings: Settings, onOpen: (id: Long, place: String?) -> Unit, onWebNovels: () -> Unit, onLink: (String) -> Unit, onStats: () -> Unit, onStorage: () -> Unit, onAbout: () -> Unit, modifier: Modifier) {
    var section by rememberSaveable { mutableStateOf(Section.Library) }
    // Null until the library has loaded, so it doesn't look empty for a moment.
    val all by remember { library.dao.all() }.collectAsState(null)
    val categories by remember { library.shelf.categories() }.collectAsState(emptyList())
    // What to search for, or null while the search is closed.
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    var status by rememberSaveable { mutableStateOf<ReadingStatus?>(null) }
    var category by rememberSaveable { mutableStateOf<Long?>(null) }
    // A deleted category filters nothing.
    val picked = category?.takeIf { id -> categories.any { it.id == id } }
    // The ids of the books selected to remove, or null while the reader isn't selecting.
    var selected by rememberSaveable { mutableStateOf<Set<Long>?>(null) }
    val menu = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    BackHandler(enabled = query != null) { query = null }
    BackHandler(enabled = menu.isOpen) { scope.launch { menu.close() } }
    ModalNavigationDrawer(
        drawerContent = {
            // The screen is already clear of the system bars.
            ModalDrawerSheet(windowInsets = WindowInsets(0)) {
                MenuTitle("Books")
                Section.entries.forEach {
                    MenuItem(it.name, it.icon, selected = section == it) {
                        section = it
                        query = null
                        scope.launch { menu.close() }
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal = 28.dp, vertical = 12.dp))
                MenuItem("Go to Web Novels", R.drawable.ic_reader_mode, selected = false, onClick = onWebNovels)
                SwitchModeItem()
            }
        },
        modifier = modifier,
        drawerState = menu,
        // Opened with its button only, as a swipe from the edge is the phone's Back.
        gesturesEnabled = menu.isOpen,
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column {
                val words = query
                if (selected != null) {
                    // The list shows the bar of the selection instead.
                } else if (words != null) {
                    SearchBar(words, "Search by title or author", onChange = { query = it }, onClose = { query = null })
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(64.dp).padding(horizontal = 4.dp)) {
                        IconButton(onClick = { scope.launch { menu.open() } }) {
                            Icon(painterResource(R.drawable.ic_menu), contentDescription = "Menu")
                        }
                        IncognitoMark(Modifier.padding(horizontal = 4.dp))
                        Text(section.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 4.dp))
                        if (section == Section.Library || section == Section.Comics) {
                            IconButton(onClick = { query = "" }) {
                                Icon(painterResource(R.drawable.ic_search), contentDescription = "Search")
                            }
                            ViewButton(settings, categories, library, status, { status = it }, picked, { category = it })
                            AddButton(library)
                        }
                        AppMenu(onAbout) { close ->
                            if (section == Section.Library || section == Section.Comics) {
                                DropdownMenuItem(
                                    text = { Text(if (section == Section.Comics) "Select comics" else "Select books") },
                                    onClick = {
                                        close()
                                        selected = emptySet()
                                    },
                                )
                            }
                            StatsItem(close, onStats)
                            StorageItem(close, onStorage)
                        }
                    }
                }
                library.progress?.let {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
                when (section) {
                    Section.Library, Section.Comics -> {
                        val comics = section == Section.Comics
                        // Each keeps its own place in the list.
                        key(section) {
                            BooksList(all?.filter { it.isComic == comics }, comics, categories, library, settings, query.orEmpty(), status, picked, selected, onSelect = { selected = it }, onOpen = { onOpen(it.id, null) })
                        }
                    }
                    Section.History -> HistoryList(all.orEmpty(), library, settings, onOpen)
                    Section.Bookmarks -> BookmarksList(all.orEmpty(), library, onOpen)
                }
            }
        }
    }
    library.message?.let { message ->
        AlertDialog(
            onDismissRequest = { library.message = null },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { library.message = null }) { Text("OK") } },
        )
    }
    library.protectionQuestion?.let { answer ->
        AlertDialog(
            // Only the buttons answer it, so a tap beside it doesn't.
            onDismissRequest = {},
            title = { Text("This may be copy-protected") },
            text = { Text("A book you are adding says it is protected. You are responsible for having the right to use it. The app doesn't remove protection, so a locked book won't open.") },
            confirmButton = { TextButton(onClick = { answer.complete(true) }) { Text("Continue") } },
            dismissButton = { TextButton(onClick = { answer.complete(false) }) { Text("Cancel") } },
        )
    }
    library.pageLink?.let { link ->
        AlertDialog(
            onDismissRequest = { library.pageLink = null },
            title = { Text("This link opens a web page") },
            text = { Text("Open the page here, sign in if it asks, and tap the site's own Download button. The app then offers to add the book.") },
            confirmButton = {
                TextButton(onClick = {
                    library.pageLink = null
                    onLink(link)
                }) { Text("Open the page") }
            },
            dismissButton = { TextButton(onClick = { library.pageLink = null }) { Text("Cancel") } },
        )
    }
}

/** A line of a side menu, with [count] at its end if there is one. */
@Composable
internal fun MenuItem(name: String, icon: Int, selected: Boolean, count: Int? = null, onClick: () -> Unit) {
    NavigationDrawerItem(
        label = { Text(name) },
        badge = count?.let { { Text(it.toString()) } },
        selected = selected,
        onClick = onClick,
        icon = { Icon(painterResource(icon), contentDescription = null) },
        modifier = Modifier.padding(horizontal = 12.dp),
    )
}

/** The name of the section at the top of its side menu, and under it that this is incognito mode. */
@Composable
internal fun MenuTitle(section: String) {
    Column(Modifier.padding(horizontal = 28.dp, vertical = 20.dp)) {
        Text(section, style = MaterialTheme.typography.titleLarge)
        if (LocalMode.current.incognito) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IncognitoMark(Modifier.size(20.dp))
                Text("Incognito mode", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** The line of both side menus that goes to incognito mode, or back. */
@Composable
internal fun SwitchModeItem() {
    val mode = LocalMode.current
    if (mode.incognito) {
        MenuItem("Leave incognito mode", R.drawable.ic_arrow_back, selected = false, onClick = mode.onSwitch)
    } else {
        MenuItem("Go to incognito mode", R.drawable.ic_incognito, selected = false, onClick = mode.onSwitch)
    }
}

/** The search box, in the place of the top bar. */
@Composable
internal fun SearchBar(query: String, hint: String, onChange: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TextField(
        value = query,
        onValueChange = onChange,
        placeholder = { Text(hint) },
        leadingIcon = {
            IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Close search") }
        },
        trailingIcon = {
            if (query.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(painterResource(R.drawable.ic_close), contentDescription = "Clear") }
        },
        singleLine = true,
        shape = RoundedCornerShape(50),
        colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).focusRequester(focus),
    )
}

/** A button for the menu of how the books are shown, sorted and filtered, with a dot while a filter is on. */
@Composable
private fun ViewButton(
    settings: Settings,
    categories: List<BookCategory>,
    library: BookLibrary,
    status: ReadingStatus?,
    onStatus: (ReadingStatus?) -> Unit,
    category: Long?,
    onCategory: (Long?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var editingCategories by remember { mutableStateOf(false) }
    val filtered = status != null || category != null
    Box {
        IconButton(onClick = { open = true }) {
            BadgedBox(badge = { if (filtered) Badge() }) {
                Icon(painterResource(R.drawable.ic_tune), contentDescription = if (filtered) "View and filters, a filter is on" else "View and filters")
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Column(Modifier.width(304.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ViewOptions(settings.booksAsList) { settings.booksAsList = it }
                Options("Sort by", BookSort.entries, settings.bookSort, { settings.bookSort = it }) { it.label }
                Options("Status", listOf(null) + ReadingStatus.entries, status, onStatus) { it?.label ?: "Any" }
                Options("Category", listOf(null) + categories.map { it.id }, category, onCategory) { id -> categories.firstOrNull { it.id == id }?.name ?: "All" }
                HorizontalDivider()
                Row {
                    TextButton(onClick = {
                        open = false
                        editingCategories = true
                    }) { Text("Edit categories") }
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = {
                            onStatus(null)
                            onCategory(null)
                        },
                        enabled = filtered,
                    ) { Text("Clear filters") }
                }
            }
        }
    }
    if (editingCategories) CategoriesDialog(categories, library, onDismiss = { editingCategories = false })
}

/** Buttons to show the library as a list or a grid. */
@Composable
internal fun ViewOptions(asList: Boolean, onChange: (asList: Boolean) -> Unit) {
    Text("View", style = MaterialTheme.typography.titleSmall)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf(false to R.drawable.ic_grid_view, true to R.drawable.ic_view_list).forEachIndexed { i, (list, icon) ->
            SegmentedButton(
                selected = asList == list,
                onClick = { onChange(list) },
                shape = SegmentedButtonDefaults.itemShape(i, 2),
                icon = { Icon(painterResource(icon), contentDescription = null, Modifier.size(18.dp)) },
                label = { Text(if (list) "List" else "Grid") },
            )
        }
    }
}

/** Chips named [title] to pick one of [options], with a tick on the [picked] one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Options(title: String, options: List<T>, picked: T, onPick: (T) -> Unit, label: (T) -> String) {
    Text(title, style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(
                selected = option == picked,
                onClick = { onPick(option) },
                label = { Text(label(option)) },
                leadingIcon = if (option == picked) {
                    { Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(18.dp)) }
                } else {
                    null
                },
            )
        }
    }
}

/**
 * The books, or [comics], that match [query], [status] and the category with id [picked], with [all]
 * null until they have loaded. While the reader is selecting, [selected] has the ids, a tap selects more and a bar removes them.
 */
@Composable
private fun BooksList(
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
    val books = sorted(chosen(all.orEmpty(), links, status, picked).filter { matches(words, it.title, it.author) }, settings.bookSort)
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
            items(books, key = { it.id }) { book ->
                val ticked = selected?.contains(book.id)
                if (settings.booksAsList) {
                    BookRow(book, library, onTap, onSelect = toggle, picked = ticked) {}
                } else {
                    BookCell(book, library, onTap, onSelect = toggle, picked = ticked)
                }
            }
        }
    }
    all?.filter { it.id in organising }?.takeIf { it.isNotEmpty() }?.let { OrganiseDialog(it, if (comics) "comics" else "books", categories, links, library, onDismiss = { organising = emptySet() }) }
    renaming?.let { NamesDialog(it, library, onDismiss = { renaming = null }) }
}

@Composable
private fun BookmarksList(books: List<Book>, library: BookLibrary, onOpen: (id: Long, place: String?) -> Unit) {
    val marks by remember { library.shelf.bookmarks() }.collectAsState(emptyList())
    val titles = books.associate { it.id to it.title }
    MarkList(
        marks,
        "Pages you bookmark in your books show up here.",
        onPick = { onOpen(it.bookId, it.place) },
        onDelete = { library.edit { shelf.deleteMark(it.id) } },
        titleOf = { listOfNotNull(titles[it.bookId], it.chapter).joinToString(" · ") },
    )
}

@Composable
private fun HistoryList(books: List<Book>, library: BookLibrary, settings: Settings, onOpen: (id: Long, place: String?) -> Unit) {
    val visits by remember { library.shelf.history() }.collectAsState(emptyList())
    val titles = books.associate { it.id to it.title }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp)) {
            Text("Record history", modifier = Modifier.padding(end = 12.dp))
            Switch(checked = settings.bookHistoryEnabled, onCheckedChange = { settings.bookHistoryEnabled = it })
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { library.edit { shelf.clearHistory() } }, enabled = visits.isNotEmpty()) { Text("Clear history") }
        }
        HorizontalDivider()
        if (visits.isEmpty()) {
            Text(
                "Books you read in the last $HISTORY_DAYS days show up here.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(32.dp),
            )
        }
        LazyColumn {
            visits.groupBy { it.day }.forEach { (day, read) ->
                item(key = day) {
                    Text(
                        LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
                items(read, key = { "${it.day}:${it.bookId}" }) { visit ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { onOpen(visit.bookId, visit.place) }.padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(titles[visit.bookId].orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(visit.chapter, "${(visit.percent * 100).toInt()}%").joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { library.edit { shelf.deleteVisit(visit.bookId, visit.day) } }) {
                            Icon(painterResource(R.drawable.ic_close), contentDescription = "Remove from history")
                        }
                    }
                }
            }
        }
    }
}

/** Some file apps don't know the types of books and list the files as plain data, ZIP or XML. */
private val PICKED_TYPES = (BOOK_TYPES + listOf("application/octet-stream", "application/zip", "text/xml", "application/xml", "application/vnd.palm")).toTypedArray()

@Composable
private fun AddButton(library: BookLibrary) {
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

/** A book in the grid. Pressing and holding it selects it. [picked] is null unless books are being selected. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookCell(book: Book, library: BookLibrary, onOpen: (Book) -> Unit, onSelect: (Book) -> Unit, picked: Boolean?) {
    Column(Modifier.combinedClickable(onLongClick = { onSelect(book) }, onClick = { onOpen(book) })) {
        Box {
            Cover(book, library, Modifier.fillMaxWidth())
            if (picked != null) {
                Surface(Modifier.align(Alignment.TopEnd).padding(4.dp), shape = RoundedCornerShape(4.dp)) { Checkbox(picked, onCheckedChange = null, Modifier.padding(4.dp)) }
            }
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
            book.author?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(percentRead(book), style = MaterialTheme.typography.bodySmall)
        }
        if (picked == null) button() else Checkbox(picked, onCheckedChange = null)
    }
}

internal fun percentRead(book: Book) = if (book.lastReadAt == null) "Not started" else "${(book.percent * 100).toInt()}%"

/** The book's cover, or its title on a plain one while there is none. */
@Composable
internal fun Cover(book: Book, library: BookLibrary, modifier: Modifier) {
    val cover by produceState<ImageBitmap?>(null, book.fingerprint) {
        value = withContext(Dispatchers.IO) { decode(library.coverOf(book)) }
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

internal fun decode(cover: File): ImageBitmap? = BitmapFactory.decodeFile(cover.path)?.asImageBitmap()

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
        text = { Text("Edit title and author") },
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
