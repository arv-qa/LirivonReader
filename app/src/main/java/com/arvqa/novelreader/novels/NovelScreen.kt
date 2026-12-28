package com.arvqa.novelreader.novels

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import com.arvqa.novelreader.data.OfflineNovel
import com.arvqa.novelreader.library.ReadingStatus
import com.arvqa.novelreader.offline.megabytes
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The page of novel [id]: where the reader is, its index and its chapters. [onContinue] goes on
 * where they stopped, [onChapter] opens a chapter and [onMore] offers it in a new tab, [onIndex]
 * opens the index web page, [onAddIndex] asks for the index of a novel that has none, [onDownload] the download of its chapters. [onDeleteSaved] deletes
 * the saved chapters, and [onRemove] takes the novel off the shelf.
 */
@Composable
fun NovelScreen(
    id: Long,
    shelf: Shelf,
    dao: OfflineDao,
    onContinue: (ShelfItem) -> Unit,
    onChapter: (OfflineChapter) -> Unit,
    onMore: (url: String) -> Unit,
    onIndex: (url: String) -> Unit,
    onAddIndex: (OfflineNovel) -> Unit,
    onDownload: (indexUrl: String) -> Unit,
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
    var removing by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }

    fun checkForNew() {
        scope.launch {
            val added = withContext(Dispatchers.IO) { runCatching { shelf.refresh(id) }.getOrNull() }
            val message = when (added) {
                null ->
                    if (counts?.followed == true) "The last chapter couldn't be loaded. Open it to see why."
                    else "The index couldn't be read. Tap Open index to see why."
                MAX_NEW_CHAPTERS -> "$added new chapters. There may be more."
                0 -> "No new chapters"
                1 -> "1 new chapter"
                else -> "$added new chapters"
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    // A novel from a backup comes without its chapters.
    LaunchedEffect(id, chapters?.isEmpty()) { if (chapters?.isEmpty() == true && shelf.refreshing == null) checkForNew() }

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
                        if (placeUrl != null) onContinue(item) else if (first != null) onChapter(first)
                    },
                    canContinue = placeUrl != null || !chapters.isNullOrEmpty(),
                    onIndex = { if (counts.followed) onAddIndex(counts.novel) else onIndex(counts.novel.indexUrl) },
                    onDownload = { onDownload(counts.novel.indexUrl) },
                    onCheck = ::checkForNew,
                )
            }
            Column {
                Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back") }
                    Spacer(Modifier.weight(1f))
                    NovelMenu(
                        canDelete = counts.verified + counts.failed + counts.waiting > 0,
                        onRename = { renaming = true },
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
                    if (fixed && counts.number > 3) list.scrollToItem(counts.number - 3)
                }
                LazyColumn(state = list, contentPadding = PaddingValues(bottom = 16.dp), modifier = Modifier.weight(1f)) {
                    if (!fixed) item(key = "head") { head() }
                    itemsIndexed(chapters.orEmpty(), key = { _, chapter -> chapter.id }) { index, chapter ->
                        ChapterRow(
                            rowTitle(index + 1, chapter.title), chapter.state == ChapterState.Verified,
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
    canContinue: Boolean,
    onIndex: () -> Unit,
    onDownload: () -> Unit,
    onCheck: () -> Unit,
) {
    val counts = item.counts ?: return
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NovelTile(item.title)
            Column {
                Text(item.title, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(item.site, style = MaterialTheme.typography.bodySmall)
                StatusButton(item.status, onStatus)
            }
        }
        Button(onClick = onContinue, enabled = canContinue, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Icon(painterResource(R.drawable.ic_play_arrow), contentDescription = null, Modifier.padding(end = 8.dp).size(18.dp))
            Text(
                when {
                    counts.novel.placeUrl == null -> "Start reading"
                    counts.number > 0 && !counts.followed -> "Continue chapter ${counts.number}"
                    else -> "Continue"
                },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            OutlinedButton(onClick = onIndex, modifier = Modifier.weight(1f)) {
                Icon(painterResource(R.drawable.ic_view_list), contentDescription = null, Modifier.padding(end = 8.dp).size(18.dp))
                Text(if (counts.followed) "Add index" else "Open index")
            }
            OutlinedButton(onClick = onDownload, modifier = Modifier.weight(1f)) {
                Icon(painterResource(R.drawable.ic_download), contentDescription = null, Modifier.padding(end = 8.dp).size(18.dp))
                Text("Download")
            }
        }
        val total = "%,d".format(Locale.US, counts.total)
        val saved = if (counts.verified > 0) " · ${counts.verified} saved · ${megabytes(counts.bytes)} on your phone" else ""
        val soFar = if (counts.followed) " so far" else ""
        Text("$total ${if (counts.total == 1) "chapter" else "chapters"}$soFar$saved", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
        if (counts.followed) {
            Text(
                "This novel's index couldn't be read. The list grows as you read, and a download follows Next to the end.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
    }
    HorizontalDivider()
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 4.dp)) {
        Text("Chapters", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        TextButton(onClick = onCheck, enabled = !checking) {
            Icon(painterResource(R.drawable.ic_refresh), contentDescription = null, Modifier.padding(end = 8.dp).size(18.dp))
            Text(if (checking) "Checking…" else "Check for new")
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
private fun NovelMenu(canDelete: Boolean, onRename: () -> Unit, onDelete: () -> Unit, onRemove: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "More options") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOfNotNull("Edit title" to onRename, ("Delete downloads" to onDelete).takeIf { canDelete }, "Remove from Web Novels" to onRemove).forEach { (label, onClick) ->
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

/** A chapter with a tick when it is [saved] on the phone; [place] says how far the reader got when it is theirs. */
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
        if (saved) {
            Icon(painterResource(R.drawable.ic_offline_pin), contentDescription = "Saved on the phone", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        }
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
