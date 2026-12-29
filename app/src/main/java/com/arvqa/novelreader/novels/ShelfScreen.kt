package com.arvqa.novelreader.novels

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.about.ShelfMenu
import com.arvqa.novelreader.books.COVER_SHAPE
import com.arvqa.novelreader.books.MenuItem
import com.arvqa.novelreader.books.MenuTitle
import com.arvqa.novelreader.books.Options
import com.arvqa.novelreader.books.SearchBar
import com.arvqa.novelreader.books.SwitchModeItem
import com.arvqa.novelreader.books.ViewOptions
import com.arvqa.novelreader.books.decode
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.data.DownloadIntent
import com.arvqa.novelreader.data.HISTORY_DAYS
import com.arvqa.novelreader.data.NovelCounts
import com.arvqa.novelreader.data.NovelStatus
import com.arvqa.novelreader.home.HomeBanner
import com.arvqa.novelreader.incognito.IncognitoMark
import com.arvqa.novelreader.incognito.LocalMode
import com.arvqa.novelreader.library.ReadingStatus
import com.arvqa.novelreader.library.SelectionBar
import com.arvqa.novelreader.library.matches
import com.arvqa.novelreader.library.searchWords
import com.arvqa.novelreader.library.toggled
import com.arvqa.novelreader.offline.SavedChapter
import com.arvqa.novelreader.settings.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The parts of Web Novels, in the order of the side menu. */
enum class ShelfSection(val icon: Int) {
    Novels(R.drawable.ic_reader_mode),
    Bookmarks(R.drawable.ic_bookmark),
    History(R.drawable.ic_history),
    Downloads(R.drawable.ic_offline_pin),
}

/** What the shelf asks for: everything that opens over it or leaves it. */
class ShelfActions(
    /** Opens the page of the novel with this id. */
    val onNovel: (Long) -> Unit,
    /** Goes on reading a novel where the reader stopped. */
    val onContinue: (ShelfItem) -> Unit,
    /** Adds a novel; one that was only read, [item], from its last chapter. */
    val onAdd: (item: ShelfItem?) -> Unit,
    /** Opens a web page. */
    val onOpen: (url: String) -> Unit,
    /** Opens a chapter in Reader Mode. */
    val onRead: (url: String) -> Unit,
    /** Offers to open a page in a new tab, in Reader Mode when [read]. */
    val onMore: (url: String, read: Boolean) -> Unit,
    /** Removes an added novel. */
    val onRemove: (Long) -> Unit,
    /** Opens the download of the novel at this address. */
    val onDownload: (indexUrl: String) -> Unit,
    /** Deletes the single chapters saved in Reader Mode at these addresses. */
    val onRemoveOffline: (urls: List<String>) -> Unit,
    val onTabs: () -> Unit,
    val onBooks: () -> Unit,
    /** Refreshes every added novel from its site, or stops that. */
    val onRefresh: () -> Unit,
    val onSettings: () -> Unit,
)

/** The shelf's items for the [novels] the reader added and the ones only ever read, or null until the database has answered, so the shelf doesn't look empty for a moment. */
@Composable
internal fun shelfItemsIn(database: AppDatabase, novels: List<NovelCounts>?): List<ShelfItem>? {
    val unlisted by remember { database.chapterProgress().unlisted() }.collectAsState(null)
    val statuses by remember { database.novelStatuses().all() }.collectAsState(emptyList())
    return novels?.let { listed ->
        unlisted?.let { read -> shelfItems(listed, read, statuses.associate { (it.siteDomain to it.novelTitle) to ReadingStatus.from(it.status) }) }
    }
}

/**
 * The Web Novels section: the novels the reader added or read, and in its side menu their
 * bookmarks, history, downloads and open tabs. [offline] are the single chapters saved in
 * Reader Mode. Laid out like [com.arvqa.novelreader.books.BooksScreen].
 */
@Composable
fun ShelfScreen(
    database: AppDatabase,
    settings: Settings,
    section: ShelfSection,
    onSection: (ShelfSection) -> Unit,
    openTabs: Int,
    offline: List<SavedChapter>,
    refreshing: RefreshProgress?,
    actions: ShelfActions,
    modifier: Modifier = Modifier,
) {
    val novels by remember { database.offline().novels() }.collectAsState(null)
    val items = shelfItemsIn(database, novels)
    // What to search for, or null while the search is closed.
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    var status by rememberSaveable { mutableStateOf<ReadingStatus?>(null) }
    // The keys of the novels selected to remove, or null while the reader isn't selecting.
    var selected by rememberSaveable { mutableStateOf<Set<String>?>(null) }
    val menu = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    BackHandler(enabled = section != ShelfSection.Novels) { onSection(ShelfSection.Novels) }
    BackHandler(enabled = query != null) { query = null }
    BackHandler(enabled = menu.isOpen) { scope.launch { menu.close() } }
    ModalNavigationDrawer(
        drawerContent = {
            // The screen is already clear of the system bars.
            ModalDrawerSheet(windowInsets = WindowInsets(0)) {
                MenuTitle("Web Novels")
                ShelfSection.entries.forEach {
                    MenuItem(it.name, it.icon, selected = section == it) {
                        query = null
                        onSection(it)
                        scope.launch { menu.close() }
                    }
                }
                MenuItem("Open tabs", R.drawable.ic_grid_view, selected = false, count = openTabs) {
                    scope.launch { menu.close() }
                    actions.onTabs()
                }
                HorizontalDivider(Modifier.padding(horizontal = 28.dp, vertical = 12.dp))
                MenuItem("Go to Books", R.drawable.ic_book, selected = false, onClick = actions.onBooks)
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
                if (section == ShelfSection.Novels && selected != null) {
                    // The list shows the bar of the selection instead.
                } else if (words != null) {
                    SearchBar(words, "Search by title or address", onChange = { query = it }, onClose = { query = null })
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(64.dp).padding(horizontal = 4.dp)) {
                        IconButton(onClick = { scope.launch { menu.open() } }) {
                            Icon(painterResource(R.drawable.ic_menu), contentDescription = "Menu")
                        }
                        IncognitoMark(Modifier.padding(horizontal = 4.dp))
                        Text(section.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 4.dp))
                        IconButton(onClick = { query = "" }) {
                            Icon(painterResource(R.drawable.ic_search), contentDescription = "Search")
                        }
                        if (section == ShelfSection.Novels) {
                            FilterButton(settings, status, onStatus = { status = it })
                            IconButton(onClick = { actions.onAdd(null) }) {
                                Icon(painterResource(R.drawable.ic_add), contentDescription = "Add a novel")
                            }
                        }
                        ShelfMenu(settings, actions.onSettings) { close ->
                            if (section == ShelfSection.Novels && !items.isNullOrEmpty()) {
                                DropdownMenuItem(
                                    text = { Text(if (refreshing == null) "Refresh all" else "Stop refreshing") },
                                    onClick = {
                                        close()
                                        actions.onRefresh()
                                    },
                                )
                            }
                        }
                    }
                }
                if (refreshing != null && section == ShelfSection.Novels) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(
                        if (refreshing.total == 0) "Refreshing…" else "Refreshing ${refreshing.at} of ${refreshing.total}…",
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                when (section) {
                    ShelfSection.Novels -> NovelsList(items, database, settings, query.orEmpty(), status, selected, onSelect = { selected = it }, actions)
                    ShelfSection.Bookmarks -> BookmarksList(database, query.orEmpty(), actions)
                    ShelfSection.History -> HistoryList(database, settings, query.orEmpty(), actions)
                    ShelfSection.Downloads -> DownloadsList(novels.orEmpty(), offline, query.orEmpty(), actions)
                }
            }
        }
    }
}

/** A button for the menu of how the novels are shown, sorted and filtered, with a dot while a filter is on. */
@Composable
private fun FilterButton(settings: Settings, status: ReadingStatus?, onStatus: (ReadingStatus?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            BadgedBox(badge = { if (status != null) Badge() }) {
                Icon(painterResource(R.drawable.ic_tune), contentDescription = if (status != null) "View and filters, a filter is on" else "View and filters")
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Column(Modifier.width(304.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ViewOptions(!settings.novelsAsGrid) { settings.novelsAsGrid = !it }
                Options("Sort by", NovelSort.entries, settings.novelSort, { settings.novelSort = it }) { it.label }
                Options("Status", listOf(null) + ReadingStatus.entries, status, onStatus) { it?.label ?: "Any" }
            }
        }
    }
}

/** The novels that match [query] and [status]. While the reader is selecting, [selected] has the keys, a tap selects more and a bar removes them. */
@Composable
private fun NovelsList(
    all: List<ShelfItem>?,
    database: AppDatabase,
    settings: Settings,
    query: String,
    status: ReadingStatus?,
    selected: Set<String>?,
    onSelect: (Set<String>?) -> Unit,
    actions: ShelfActions,
) {
    val everything = query.isBlank() && status == null
    val items = shown(all.orEmpty(), query, status, settings.novelSort)
    val last = lastRead(all.orEmpty())
    val toggle = { item: ShelfItem -> onSelect(selected.toggled(item.key)) }
    val scope = rememberCoroutineScope()
    val incognito = LocalMode.current.incognito
    if (selected != null) {
        val chosen = items.filter { it.key in selected }
        SelectionBar(
            chosen.size, "novel", if (chosen.size == 1) LOST_WITH_NOVEL else "Your places in them and their saved chapters are deleted. Bookmarks, history and highlights stay.",
            onAll = { onSelect(items.map { it.key }.toSet()) },
            onRemove = {
                scope.launch { chosen.forEach { remove(it, database, actions) } }
                onSelect(null)
            },
            onClose = { onSelect(null) },
        ) {
            NovelMenu(chosen, actions, onStatus = { status -> scope.launch(Dispatchers.IO) { chosen.forEach { saveStatus(database, it, status) } } }, onDone = { onSelect(null) })
        }
    }
    LazyVerticalGrid(
        columns = if (settings.novelsAsGrid) GridCells.Adaptive(104.dp) else GridCells.Fixed(1),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (settings.novelsAsGrid) 12.dp else 0.dp),
    ) {
        if (everything) {
            if (!incognito) item(key = "banner", span = { GridItemSpan(maxLineSpan) }) { HomeBanner(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(88.dp)) }
            if (last != null) {
                item(key = "continue", span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        NovelRow(
                            last, listOf(last.chapter, "${(last.percent * 100).toInt()}% of the chapter"),
                            onClick = { if (selected != null) toggle(last) else actions.onContinue(last) },
                            onSelect = { toggle(last) },
                            picked = selected?.contains(last.key),
                        ) {
                            FilledTonalButton(onClick = { actions.onContinue(last) }) { Text("Continue") }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
        if (all != null && items.isEmpty()) {
            item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                if (everything && incognito) AboutIncognito(onAdd = { actions.onAdd(null) }) else Empty(
                    if (everything) "Tap + to add a novel by the address of any of its chapters. In Chrome, open a chapter and tap Share, then Lirivon."
                    else "No novels match.",
                )
            }
        }
        items(items, key = { it.key }) { item ->
            val onClick = { if (selected != null) toggle(item) else item.counts?.let { actions.onNovel(it.novel.id) } ?: actions.onContinue(item) }
            val picked = selected?.contains(item.key)
            if (settings.novelsAsGrid) {
                NovelCell(item, onClick, onSelect = { toggle(item) }, picked, onAdd = { actions.onAdd(item) })
            } else {
                NovelRow(item, listOf(item.site, item.line), onClick, onSelect = { toggle(item) }, picked) {
                    if (item.counts == null) OutlinedButton(onClick = { actions.onAdd(item) }) { Text("Add novel") }
                }
            }
        }
    }
}

/** A novel in the grid. Pressing and holding it selects it. [picked] is null unless novels are being selected. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NovelCell(item: ShelfItem, onClick: () -> Unit, onSelect: () -> Unit, picked: Boolean?, onAdd: () -> Unit) {
    Column(Modifier.combinedClickable(onLongClick = onSelect, onClick = onClick)) {
        Box {
            NovelCover(item, Modifier.fillMaxWidth().aspectRatio(COVER_SHAPE), MaterialTheme.typography.displayMedium)
            if (picked != null) {
                Surface(Modifier.align(Alignment.TopEnd).padding(4.dp), shape = RoundedCornerShape(4.dp)) { Checkbox(picked, onCheckedChange = null, Modifier.padding(4.dp)) }
            }
        }
        Text(item.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(item.line, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (item.counts == null && picked == null) {
            TextButton(onClick = onAdd, contentPadding = PaddingValues(0.dp)) { Text("Add novel") }
        }
    }
}

/** A novel with [lines] under its title and [button] at its end. Pressing and holding it selects it. [picked] is null unless novels are being selected. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NovelRow(
    item: ShelfItem,
    lines: List<String>,
    onClick: () -> Unit,
    onSelect: () -> Unit,
    picked: Boolean?,
    button: @Composable () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().combinedClickable(onLongClick = onSelect, onClick = onClick).padding(vertical = 8.dp),
    ) {
        NovelCover(item)
        Column(Modifier.weight(1f)) {
            Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (picked == null) button() else Checkbox(picked, onCheckedChange = null)
    }
}

/** What can be done with the selected novels besides removing them. Each calls [onDone] first. */
@Composable
private fun NovelMenu(items: List<ShelfItem>, actions: ShelfActions, onStatus: (ReadingStatus) -> Unit, onDone: () -> Unit) {
    items.singleOrNull()?.chapterUrl?.let { url ->
        DropdownMenuItem(
            text = { Text("Open in a new tab") },
            onClick = {
                onDone()
                actions.onMore(url, true)
            },
        )
    }
    ReadingStatus.entries.forEach { option ->
        DropdownMenuItem(
            text = { Text(option.label) },
            leadingIcon = { if (items.all { it.status == option }) Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(18.dp)) },
            onClick = {
                onDone()
                onStatus(option)
            },
        )
    }
}

/** Takes [item] off the shelf. */
private suspend fun remove(item: ShelfItem, database: AppDatabase, actions: ShelfActions) {
    item.counts?.let { actions.onRemove(it.novel.id) }
    item.progress?.let {
        database.chapterProgress().deleteNovel(it.siteDomain, it.novelTitle)
        database.novelStatuses().delete(it.siteDomain, it.novelTitle.orEmpty())
    }
}

private suspend fun saveStatus(database: AppDatabase, item: ShelfItem, status: ReadingStatus) {
    item.counts?.let { database.offline().setStatus(it.novel.id, status.name) }
    item.progress?.let { database.novelStatuses().save(NovelStatus(it.siteDomain, it.novelTitle.orEmpty(), status.name, System.currentTimeMillis())) }
}

private const val LOST_WITH_NOVEL = "Your place in it and its saved chapters are deleted. Bookmarks, history and highlights stay."

/** Asks before a novel is taken off the shelf. */
@Composable
internal fun RemoveDialog(title: String, onDismiss: () -> Unit, onRemove: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remove “$title”?") },
        text = { Text(LOST_WITH_NOVEL) },
        confirmButton = { TextButton(onClick = onRemove) { Text("Remove") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private val TILE_COLORS = listOf(0xFF24404E, 0xFF5B2333, 0xFF2D2A55, 0xFF455F3F, 0xFF4A6B8A, 0xFF6B4A2B).map(::Color)

/** The novel's cover, or its [NovelTile] while there is none. */
@Composable
internal fun NovelCover(item: ShelfItem, modifier: Modifier = Modifier, letter: TextStyle = MaterialTheme.typography.titleLarge) {
    val app = LocalContext.current.applicationContext
    val novel = item.counts?.novel
    // Keyed by when it was saved, so a new one shows at once.
    val cover by produceState<ImageBitmap?>(null, novel?.id, novel?.coverAt) {
        value = if (novel?.coverAt == null) null else withContext(Dispatchers.IO) { decode(novelCover(app, novel.id)) }
    }
    val picture = cover
    if (picture == null) NovelTile(item.title, modifier, letter)
    else Image(picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.size(width = 48.dp, height = 60.dp).clip(RoundedCornerShape(6.dp)))
}

/** Stands in for a cover: the novel's first letter on a colour of its own. */
@Composable
internal fun NovelTile(title: String, modifier: Modifier = Modifier, letter: TextStyle = MaterialTheme.typography.titleLarge) {
    Box(
        modifier.size(width = 48.dp, height = 60.dp).clip(RoundedCornerShape(6.dp)).background(TILE_COLORS[Math.floorMod(title.hashCode(), TILE_COLORS.size)]),
        contentAlignment = Alignment.Center,
    ) {
        Text(initialOf(title), style = letter, fontWeight = FontWeight.Medium, color = Color.White)
    }
}

/** A page with its title and address, and a button to take it off the list. Pressing and holding it offers a new tab. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PageRow(title: String?, url: String, remove: String, onOpen: () -> Unit, onMore: () -> Unit, onRemove: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().combinedClickable(onLongClick = onMore, onClick = onOpen).padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title ?: url, style = MaterialTheme.typography.titleMedium, maxLines = 2)
            Text(url, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onRemove) { Icon(painterResource(R.drawable.ic_close), contentDescription = remove) }
    }
    HorizontalDivider()
}

@Composable
private fun BookmarksList(database: AppDatabase, query: String, actions: ShelfActions) {
    val all by remember { database.bookmarks().all() }.collectAsState(emptyList())
    val words = searchWords(query)
    val bookmarks = all.filter { matches(words, it.title, it.url) }
    val scope = rememberCoroutineScope()
    if (bookmarks.isEmpty()) Empty(if (query.isBlank()) "Pages you bookmark show up here." else "No bookmarks match.")
    LazyColumn {
        items(bookmarks, key = { it.key }) { bookmark ->
            PageRow(
                bookmark.title, bookmark.url, "Remove bookmark",
                onOpen = { actions.onOpen(bookmark.url) },
                onMore = { actions.onMore(bookmark.url, false) },
                onRemove = { scope.launch { database.bookmarks().delete(bookmark.key) } },
            )
        }
    }
}

@Composable
private fun HistoryList(database: AppDatabase, settings: Settings, query: String, actions: ShelfActions) {
    val all by remember { database.history().all() }.collectAsState(emptyList())
    val words = searchWords(query)
    val history = all.filter { matches(words, it.title, it.url) }
    val scope = rememberCoroutineScope()
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp)) {
        Text("Record history", modifier = Modifier.padding(end = 12.dp))
        Switch(checked = settings.historyEnabled, onCheckedChange = { settings.historyEnabled = it })
        Spacer(Modifier.weight(1f))
        TextButton(onClick = { scope.launch { database.history().clear() } }, enabled = all.isNotEmpty()) { Text("Clear history") }
    }
    HorizontalDivider()
    if (history.isEmpty()) Empty(if (query.isBlank()) "Pages you visit in the last $HISTORY_DAYS days show up here." else "No history matches.")
    LazyColumn {
        items(history, key = { it.id }) { entry ->
            PageRow(
                entry.title, entry.url, "Remove from history",
                onOpen = { actions.onOpen(entry.url) },
                onMore = { actions.onMore(entry.url, false) },
                onRemove = { scope.launch { database.history().delete(entry.id) } },
            )
        }
    }
}

/** The novels with chapters on the phone, then the single chapters saved in Reader Mode, by novel. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadsList(novels: List<NovelCounts>, offline: List<SavedChapter>, query: String, actions: ShelfActions) {
    val words = searchWords(query)
    val downloads = novels.filter { it.verified + it.failed + it.waiting > 0 && matches(words, it.novel.title, it.novel.indexUrl) }
    val chapters = offline.filter { matches(words, it.novelTitle, it.chapterTitle, it.url) }
        .groupBy { it.novelTitle ?: Uri.parse(it.url).host.orEmpty() }
    if (downloads.isEmpty() && chapters.isEmpty()) {
        Empty(if (query.isBlank()) "Novels and chapters you save with the download arrow show up here." else "No saved chapters match.")
    }
    LazyColumn {
        items(downloads, key = { "download:${it.novel.id}" }) { download ->
            Column(Modifier.fillMaxWidth().clickable { actions.onDownload(download.novel.indexUrl) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(download.novel.title ?: download.novel.siteDomain, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${download.verified} of ${download.total} chapters saved" + when (download.novel.intent) {
                        DownloadIntent.Running -> " · Downloading"
                        DownloadIntent.Paused -> " · Paused"
                        else -> ""
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            HorizontalDivider()
        }
        chapters.forEach { (novel, saved) ->
            item(key = "novel:$novel") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, top = 8.dp)) {
                    Text(novel, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { actions.onRemoveOffline(saved.map { it.url }) }) { Text("Delete all") }
                }
            }
            items(saved, key = { it.url }) { chapter ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(onLongClick = { actions.onMore(chapter.url, true) }, onClick = { actions.onRead(chapter.url) })
                        .padding(start = 32.dp),
                ) {
                    Text(chapter.chapterTitle ?: chapter.url, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    IconButton(onClick = { actions.onRemoveOffline(listOf(chapter.url)) }) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = "Delete the offline copy")
                    }
                }
            }
            item(key = "divider:$novel") { HorizontalDivider() }
        }
    }
}

@Composable
private fun Empty(message: String) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(message, style = MaterialTheme.typography.bodyMedium)
    }
}

/** What incognito mode is, on its shelf until a novel is there. */
@Composable
private fun AboutIncognito(onAdd: () -> Unit) {
    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text("A separate library, just for incognito mode", style = MaterialTheme.typography.headlineSmall)
        Point(R.drawable.ic_reader_mode, "Its own shelf", "What you add here never shows in normal mode, and your normal library never shows here.")
        Point(R.drawable.ic_history, "Its own history and bookmarks", "History is kept for $HISTORY_DAYS days, bookmarks until you remove them.")
        Point(R.drawable.ic_offline_pin, "Private files", "Downloads stay out of the Lirivon folder and out of automatic backups.")
        Point(R.drawable.ic_normal_web, "Not hidden from websites", "Sites and your internet provider still see your visits.")
        Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
            Icon(painterResource(R.drawable.ic_add), contentDescription = null, Modifier.padding(end = 8.dp).size(20.dp))
            Text("Add a novel")
        }
    }
}

@Composable
private fun Point(icon: Int, title: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
