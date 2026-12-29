package com.arvqa.novelreader.novels

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.books.COVER_SHAPE
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.data.HISTORY_DAYS
import com.arvqa.novelreader.data.NovelStatus
import com.arvqa.novelreader.home.HomeBanner
import com.arvqa.novelreader.incognito.LocalMode
import com.arvqa.novelreader.library.ReadingStatus
import com.arvqa.novelreader.library.SelectionBar
import com.arvqa.novelreader.library.toggled
import com.arvqa.novelreader.settings.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** The novels that match [query] and [status]. While the reader is selecting, [selected] has the keys, a tap selects more and a bar removes them. */
@Composable
internal fun NovelsList(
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
