package com.arvqa.novelreader.novels

import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.data.DownloadIntent
import com.arvqa.novelreader.data.HISTORY_DAYS
import com.arvqa.novelreader.data.NovelCounts
import com.arvqa.novelreader.library.matches
import com.arvqa.novelreader.library.searchWords
import com.arvqa.novelreader.offline.SavedChapter
import com.arvqa.novelreader.settings.Settings
import kotlinx.coroutines.launch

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
internal fun BookmarksList(database: AppDatabase, query: String, actions: ShelfActions) {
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
internal fun HistoryList(database: AppDatabase, settings: Settings, query: String, actions: ShelfActions) {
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
internal fun DownloadsList(novels: List<NovelCounts>, offline: List<SavedChapter>, query: String, actions: ShelfActions) {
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
internal fun Empty(message: String) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(message, style = MaterialTheme.typography.bodyMedium)
    }
}
