package com.arvqa.novelreader.books

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.about.AppMenu
import com.arvqa.novelreader.appearance.LocalDateTimeFormats
import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.data.BookCategory
import com.arvqa.novelreader.data.HISTORY_DAYS
import com.arvqa.novelreader.incognito.IncognitoMark
import com.arvqa.novelreader.library.HistoryControls
import com.arvqa.novelreader.library.MenuItem
import com.arvqa.novelreader.library.MenuTitle
import com.arvqa.novelreader.library.Options
import com.arvqa.novelreader.library.ReadingStatus
import com.arvqa.novelreader.library.SearchBar
import com.arvqa.novelreader.library.SwitchModeItem
import com.arvqa.novelreader.library.ViewOptions
import com.arvqa.novelreader.library.percentText
import com.arvqa.novelreader.settings.Settings
import java.time.LocalDate
import kotlinx.coroutines.launch

/**
 * The Books section: the books in the [library], and the book being read over it.
 * [onWebNovels] opens the Web Novels section, [onLink] opens a link from a book as a
 * web page, [onHighlights] opens the list of highlights, and [onSettings] opens Settings.
 */
@Composable
fun BooksScreen(library: BookLibrary, settings: Settings, onWebNovels: () -> Unit, onLink: (String) -> Unit, onHighlights: () -> Unit, onSettings: () -> Unit, modifier: Modifier = Modifier) {
    // Kept when Android closes the app, so the book is open again on return.
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    // Where to open it, for a bookmark, a highlight or a day in the history, instead of where the reader stopped.
    var openAt by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(library.toOpen) {
        val id = library.toOpen ?: return@LaunchedEffect
        openAt = library.toOpenAt
        openId = id
        library.toOpen = null
        library.toOpenAt = null
    }

    LaunchedEffect(Unit) { library.findNew() }

    BackHandler(onBack = onWebNovels)
    LibraryScreen(
        library, settings,
        onOpen = { id, place ->
            openAt = place
            openId = id
        },
        onWebNovels = onWebNovels,
        onLink = onLink,
        onHighlights = onHighlights,
        onSettings = onSettings,
        modifier = modifier,
    )
    openId?.let { OpenBook(it, openAt, library, settings, onLink, onClose = { openId = null }, modifier = modifier) }
}

/** The parts of Books, in the order of the side menu. */
private enum class Section(val icon: Int) {
    Library(R.drawable.ic_book),
    Comics(R.drawable.ic_comics),
    History(R.drawable.ic_history),
    Bookmarks(R.drawable.ic_bookmark),
}

@Composable
private fun LibraryScreen(library: BookLibrary, settings: Settings, onOpen: (id: Long, place: String?) -> Unit, onWebNovels: () -> Unit, onLink: (String) -> Unit, onHighlights: () -> Unit, onSettings: () -> Unit, modifier: Modifier) {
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
                MenuItem("Highlights", R.drawable.ic_highlight, selected = false) {
                    scope.launch { menu.close() }
                    onHighlights()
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
                    SearchBar(words, "Search by title, author or series", onChange = { query = it }, onClose = { query = null })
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
                        AppMenu(onSettings)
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
                Options("Group by", BookGroup.entries, settings.bookGroup, { settings.bookGroup = it }) { it.label }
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
        HistoryControls(settings.bookHistoryEnabled, { settings.bookHistoryEnabled = it }, nothing = visits.isEmpty()) { library.edit { shelf.clearHistory() } }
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
                        LocalDateTimeFormats.current.fullDate(LocalDate.ofEpochDay(day)),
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
                                listOfNotNull(visit.chapter, percentText(visit.percent)).joinToString(" · "),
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
