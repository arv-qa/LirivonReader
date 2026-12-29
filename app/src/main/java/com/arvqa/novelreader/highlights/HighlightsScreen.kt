package com.arvqa.novelreader.highlights

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.incognito.IncognitoMark
import com.arvqa.novelreader.library.BackButton
import com.arvqa.novelreader.library.Heading
import com.arvqa.novelreader.reader.HIGHLIGHT_COLORS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Kind(val label: String) { All("All"), Novels("Web Novels"), Books("Books") }

/** Every highlight in the web novels and books of [database], by title. [onOpen] opens one where it was made. */
@Composable
fun HighlightsScreen(database: AppDatabase, onOpen: (Passage) -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Null until the database has answered, so the screen doesn't look empty for a moment.
    val web by remember { database.highlights().titled() }.collectAsState(null)
    val marks by remember { database.bookShelf().highlights() }.collectAsState(null)
    val books by remember { database.books().all() }.collectAsState(null)
    var kind by rememberSaveable { mutableStateOf(Kind.All) }
    val shown = remember(web, marks, books, kind) {
        highlighted(
            (web ?: return@remember null).takeIf { kind != Kind.Books }.orEmpty(),
            (marks ?: return@remember null).takeIf { kind != Kind.Novels }.orEmpty(),
            books ?: return@remember null,
        )
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri == null || shown == null) return@rememberLauncherForActivityResult
        scope.launch {
            val message = try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(highlightsText(shown)) }
                }
                "Highlights saved"
            } catch (e: Exception) {
                SessionLog.log("Saving highlights failed: ${e.javaClass.simpleName}", e)
                "Couldn't save the highlights: ${e.message}"
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    Surface(modifier.fillMaxSize()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BackButton(onBack)
                IncognitoMark(Modifier.padding(end = 8.dp))
                Text("Highlights", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = { save.launch("Lirivon highlights.txt") }, enabled = !shown.isNullOrEmpty()) {
                    Icon(painterResource(R.drawable.ic_download), contentDescription = "Save to a file")
                }
            }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Kind.entries.forEach { FilterChip(selected = it == kind, onClick = { kind = it }, label = { Text(it.label) }) }
            }
            if (shown?.isEmpty() == true) {
                Text(
                    "Nothing is highlighted yet. In Reader Mode or a book, hold a word to select text, then pick a colour.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(32.dp),
                )
            }
            LazyColumn(contentPadding = PaddingValues(start = 16.dp, bottom = 24.dp)) {
                shown?.forEach { title ->
                    item { Heading(title.title) }
                    items(title.passages) { passage ->
                        PassageRow(passage, onOpen = { onOpen(passage) }) {
                            scope.launch {
                                passage.web?.let { database.highlights().delete(listOf(it)) }
                                passage.mark?.let { database.bookShelf().deleteMark(it.id) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PassageRow(passage: Passage, onOpen: () -> Unit, onRemove: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 8.dp),
    ) {
        Box(Modifier.size(16.dp).clip(CircleShape).background(HIGHLIGHT_COLORS[passage.color.coerceIn(HIGHLIGHT_COLORS.indices)]))
        Column(Modifier.weight(1f)) {
            passage.chapter?.let { Text(it, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(passage.text, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
            passage.note?.let { Text("Note: $it", style = MaterialTheme.typography.bodySmall) }
        }
        IconButton(onClick = onRemove) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = "Remove highlight")
        }
    }
}
