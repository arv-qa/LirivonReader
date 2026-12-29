package com.arvqa.novelreader.novels

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.data.ChapterState
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.OfflineDao
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.library.ReadingStatus
import com.arvqa.novelreader.offline.SavedChapter
import com.arvqa.novelreader.offline.megabytes
import com.arvqa.novelreader.settings.Settings
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The page of novel [id]: where the reader is and its chapters. [savedAlone] are the chapters saved
 * one by one, apart from the novel's download. [onContinue] goes on where they stopped, [onChapter] opens a
 * chapter and [onMore] offers it in a new tab, [onSite] opens the web page of a novel with no chapters listed,
 * [onDownload] the download of its chapters. [onMoved] is told which chapters have a new address, by the old one. [onDeleteSaved] deletes
 * the saved chapters, and [onRemove] takes the novel off the shelf.
 */
@Composable
fun NovelScreen(
    id: Long,
    shelf: Shelf,
    dao: OfflineDao,
    settings: Settings,
    savedAlone: List<SavedChapter>,
    onContinue: (ShelfItem) -> Unit,
    onChapter: (OfflineChapter) -> Unit,
    onMore: (url: String) -> Unit,
    onSite: (url: String) -> Unit,
    onDownload: (indexUrl: String) -> Unit,
    onMoved: (moves: Map<String, String>) -> Unit,
    onDeleteSaved: () -> Unit,
    onRemove: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val novels by remember { dao.novels() }.collectAsState(null)
    val counts = novels?.find { it.novel.id == id }
    // Null until the database has answered.
    val chapters by remember(id) { dao.listed(id) }.collectAsState(null)
    var renaming by rememberSaveable { mutableStateOf(false) }
    // The Edit address dialog. [moving] stays set while a page is read, even with the dialog hidden.
    var moving by remember { mutableStateOf<Adding?>(null) }
    var movingShown by remember { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }

    fun checkForNew() {
        scope.launch {
            val message = when (withContext(Dispatchers.IO) { runCatching { shelf.hasNext(id) }.getOrNull() }) {
                null -> "The last chapter couldn't be checked. Open it to see why."
                true -> "There is a new chapter. Open the last one in the list and tap Next."
                false -> "No new chapters"
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            shelf.fetchDetails(id)
        }
    }

    fun changeAddress(address: String) {
        moving = Adding(address, busy = true)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    // The rest is done here as well, so that leaving the page meanwhile doesn't stop it.
                    shelf.changeAddress(id, address).also {
                        if (it is Readdressed.Done) {
                            onMoved(it.moves)
                            shelf.fetchDetails(id)
                        }
                    }
                } catch (e: Exception) {
                    SessionLog.log("Change a novel's address failed: ${e.javaClass.simpleName}", e)
                    Readdressed.Failed("The address couldn't be changed.")
                }
            }
            when (result) {
                is Readdressed.Done -> {
                    moving = null
                    Toast.makeText(context, result.note, Toast.LENGTH_LONG).show()
                }
                is Readdressed.Failed -> {
                    moving = Adding(address, note = result.reason)
                    movingShown = true
                }
            }
        }
    }

    val alone = remember(savedAlone) { savedAlone.mapTo(HashSet()) { normalizeUrl(it.url) } }
    fun isSaved(chapter: OfflineChapter) = chapter.state == ChapterState.Verified || chapter.url in alone
    val positions = remember(chapters) { chapters.orEmpty().withIndex().associate { (i, chapter) -> chapter.id to i + 1 } }
    val sort = settings.chapterSort
    // Only sorting by when chapters were read needs the pages opened.
    val readAt by remember(sort) {
        if (sort != ChapterSort.LastRead) flowOf(emptyMap())
        else dao.opened().map { pages -> pages.sortedBy { it.at }.associate { normalizeUrl(it.url) to it.at } }.flowOn(Dispatchers.Default)
    }.collectAsState(emptyMap())
    val shown = remember(chapters, sort, readAt, alone) { sorted(chapters.orEmpty(), sort, readAt, ::isSaved) }

    Surface(modifier.fillMaxSize()) {
        if (counts == null) return@Surface
        val item = shelfItems(listOf(counts.copy(novel = counts.novel.copy(onShelf = true))), emptyList(), emptyMap()).single()
        val placeUrl = counts.novel.placeUrl
        BoxWithConstraints {
            // On a phone held sideways the top would leave no room for the chapters, so it scrolls with them.
            val fixed = maxHeight > 560.dp
            val head = @Composable {
                Head(
                    item, checking = shelf.refreshing == id,
                    onStatus = { scope.launch(Dispatchers.IO) { dao.setStatus(id, it.name) } },
                    onContinue = {
                        val first = chapters?.firstOrNull()
                        if (placeUrl != null) onContinue(item) else if (first != null) onChapter(first) else onSite(counts.novel.indexUrl)
                    },
                    onDownload = { onDownload(counts.novel.indexUrl) },
                    onCheck = ::checkForNew,
                    sort = sort,
                    onSort = { settings.chapterSort = it },
                )
            }
            Column {
                Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back") }
                    Spacer(Modifier.weight(1f))
                    NovelMenu(
                        canDelete = counts.verified + counts.failed + counts.waiting > 0,
                        onRename = { renaming = true },
                        onMove = {
                            if (moving?.busy != true) moving = Adding(counts.novel.pageUrl ?: counts.novel.indexUrl)
                            movingShown = true
                        },
                        onDelete = { deleting = true },
                        onRemove = { removing = true },
                    )
                }
                if (fixed) head()
                val list = rememberLazyListState()
                // Opens at the reader's chapter, with the two before it.
                var placed by rememberSaveable(id) { mutableStateOf(false) }
                LaunchedEffect(chapters != null) {
                    if (chapters == null || placed) return@LaunchedEffect
                    placed = true
                    val place = shown.indexOfFirst { it.url == placeUrl }
                    if (fixed && place > 2) list.scrollToItem(place - 2)
                }
                LazyColumn(state = list, contentPadding = PaddingValues(bottom = 16.dp), modifier = Modifier.weight(1f)) {
                    if (!fixed) item(key = "head") { head() }
                    items(shown, key = { it.id }) { chapter ->
                        ChapterRow(
                            rowTitle(positions[chapter.id].takeUnless { counts.followed }, chapter.title, chapter.url), isSaved(chapter),
                            place = if (chapter.url == placeUrl) "Your place · ${(item.percent * 100).toInt()}%" else null,
                            onClick = { onChapter(chapter) },
                            onLongClick = { onMore(chapter.url) },
                        )
                    }
                }
            }
        }
        if (renaming) {
            RenameDialog(item.title, onDismiss = { renaming = false }) { title ->
                renaming = false
                scope.launch(Dispatchers.IO) { dao.setTitle(id, title) }
            }
        }
        moving?.takeIf { movingShown }?.let {
            AddNovelDialog(
                it, onChange = { typed -> moving = typed }, onAdd = ::changeAddress, onDismiss = { movingShown = false },
                title = "Edit address",
                label = "Web address",
                help = "Give the novel's page, or one of its chapters, on the site you read it on now. If the site only moved, your place and all the chapters move along. On another site you go on from the chapter you give.",
                action = "Save",
            )
        }
        if (removing) {
            RemoveDialog(item.title, onDismiss = { removing = false }) {
                removing = false
                onRemove()
            }
        }
        if (deleting) {
            AlertDialog(
                onDismissRequest = { deleting = false },
                title = { Text("Delete the downloads?") },
                text = { Text("This removes the novel's saved chapters from the phone. The novel stays on your shelf, with your place in it.") },
                confirmButton = {
                    TextButton(onClick = {
                        deleting = false
                        onDeleteSaved()
                    }) { Text("Delete") }
                },
                dismissButton = { TextButton(onClick = { deleting = false }) { Text("Keep") } },
            )
        }
    }
}

/** The top of a novel's page, down to the Chapters heading. */
@Composable
private fun Head(
    item: ShelfItem,
    checking: Boolean,
    onStatus: (ReadingStatus) -> Unit,
    onContinue: () -> Unit,
    onDownload: () -> Unit,
    onCheck: () -> Unit,
    sort: ChapterSort,
    onSort: (ChapterSort) -> Unit,
) {
    val counts = item.counts ?: return
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NovelCover(item)
            Column {
                Text(item.title, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(item.site, SiteStatus.from(counts.novel.siteStatus)?.label).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                StatusButton(item.status, onStatus)
            }
        }
        Button(onClick = onContinue, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Icon(painterResource(R.drawable.ic_play_arrow), contentDescription = null, Modifier.padding(end = 8.dp).size(18.dp))
            Text(
                when {
                    counts.novel.placeUrl == null -> "Start reading"
                    counts.number > 0 && !counts.followed -> "Continue chapter ${counts.number}"
                    else -> "Continue"
                },
            )
        }
        OutlinedButton(onClick = onDownload, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Icon(painterResource(R.drawable.ic_download), contentDescription = null, Modifier.padding(end = 8.dp).size(18.dp))
            Text("Download")
        }
        val total = "%,d".format(Locale.US, counts.total)
        val saved = if (counts.verified > 0) " · ${counts.verified} saved · ${megabytes(counts.bytes)} on your phone" else ""
        val soFar = if (counts.followed) " so far" else ""
        Text("$total ${if (counts.total == 1) "chapter" else "chapters"}$soFar$saved", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
        if (counts.followed) {
            Text(
                "The list has the chapters you opened or downloaded.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        counts.novel.summary?.let { Summary(it) }
    }
    HorizontalDivider()
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 4.dp)) {
        Text("Chapters", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        TextButton(onClick = onCheck, enabled = !checking) {
            Icon(painterResource(R.drawable.ic_refresh), contentDescription = null, Modifier.padding(end = 8.dp).size(18.dp))
            Text(if (checking) "Checking…" else "Check for new")
        }
        SortButton(sort, onSort)
    }
}

/** What the novel is about: its first line, or all of [text] once tapped. A long one scrolls, so the chapters keep their room. */
@Composable
private fun Summary(text: String) {
    var open by rememberSaveable(text) { mutableStateOf(false) }
    var longer by remember(text) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = open || longer, onClickLabel = if (open) "Show less" else "Show the whole description") { open = !open }.padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = if (open) Int.MAX_VALUE else 1,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!open) longer = it.hasVisualOverflow },
            modifier = Modifier.weight(1f).then(if (open) Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState()) else Modifier),
        )
        if (open || longer) Text(if (open) "Less" else "More", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

/** A button for the menu of how the chapters are sorted. */
@Composable
private fun SortButton(sort: ChapterSort, onSort: (ChapterSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_sort), contentDescription = "Sort chapters: ${sort.label}") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ChapterSort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    trailingIcon = { if (option == sort) Icon(painterResource(R.drawable.ic_check), contentDescription = "Selected") },
                    onClick = {
                        open = false
                        onSort(option)
                    },
                )
            }
        }
    }
}

/** A novel's [status], which opens a menu to change it. */
@Composable
private fun StatusButton(status: ReadingStatus, onPick: (ReadingStatus) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 0.dp)) { Text("${status.label} ▾") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ReadingStatus.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = {
                        open = false
                        onPick(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun NovelMenu(canDelete: Boolean, onRename: () -> Unit, onMove: () -> Unit, onDelete: () -> Unit, onRemove: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "More options") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOfNotNull("Edit title" to onRename, "Edit address" to onMove, ("Delete downloads" to onDelete).takeIf { canDelete }, "Remove from Web Novels" to onRemove).forEach { (label, onClick) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        open = false
                        onClick()
                    },
                )
            }
        }
    }
}

/** A chapter with a tick when it is [saved] on the phone, or else a cloud; [place] says how far the reader got when it is theirs. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChapterRow(title: String, saved: Boolean, place: String?, onClick: () -> Unit, onLongClick: () -> Unit) {
    val here = place != null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(if (here) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
            .combinedClickable(onLongClick = onLongClick, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (here) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            place?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        Icon(
            painterResource(if (saved) R.drawable.ic_offline_pin else R.drawable.ic_cloud),
            contentDescription = if (saved) "Downloaded" else "Not downloaded",
            Modifier.padding(start = 12.dp).size(20.dp),
            tint = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        )
    }
}

@Composable
private fun RenameDialog(title: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(title) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit title") },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onSave(text.trim()) }, enabled = text.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
