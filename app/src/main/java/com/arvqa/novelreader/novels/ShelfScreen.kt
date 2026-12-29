package com.arvqa.novelreader.novels

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.about.ShelfMenu
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.data.NovelCounts
import com.arvqa.novelreader.incognito.IncognitoMark
import com.arvqa.novelreader.library.MenuItem
import com.arvqa.novelreader.library.MenuTitle
import com.arvqa.novelreader.library.Options
import com.arvqa.novelreader.library.ReadingStatus
import com.arvqa.novelreader.library.SearchBar
import com.arvqa.novelreader.library.SwitchModeItem
import com.arvqa.novelreader.library.ViewOptions
import com.arvqa.novelreader.offline.SavedChapter
import com.arvqa.novelreader.settings.Settings
import kotlinx.coroutines.launch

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
    /** Opens the list of highlights. */
    val onHighlights: () -> Unit,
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
                MenuItem("Highlights", R.drawable.ic_highlight, selected = false) {
                    scope.launch { menu.close() }
                    actions.onHighlights()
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
