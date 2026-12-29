package com.arvqa.novelreader.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.books.BookLibrary
import com.arvqa.novelreader.books.Cover
import com.arvqa.novelreader.books.lastRead
import com.arvqa.novelreader.books.percentRead
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.novels.NovelTile
import com.arvqa.novelreader.novels.ShelfItem
import com.arvqa.novelreader.novels.lastRead
import com.arvqa.novelreader.novels.shelfItemsIn

/** The novel, the book and the comic read last, to go on with at once. Nothing shows until one was read. */
@Composable
fun ContinueReading(database: AppDatabase, library: BookLibrary, onNovel: (ShelfItem) -> Unit, onBook: (Book) -> Unit) {
    val novels by remember { database.offline().novels() }.collectAsState(null)
    val books by remember { library.dao.all() }.collectAsState(null)
    val novel = lastRead(shelfItemsIn(database, novels).orEmpty())
    val (comics, others) = books.orEmpty().partition { it.isComic }
    val lastBooks = listOfNotNull(lastRead(others), lastRead(comics))
    if (novel == null && lastBooks.isEmpty()) return
    Column(Modifier.padding(top = 20.dp).fillMaxWidth()) {
        Text("Continue reading", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(vertical = 4.dp)) {
                novel?.let { ResumeRow(it.title, "Web novel", it.chapter, onClick = { onNovel(it) }) { NovelTile(it.title) } }
                lastBooks.forEach { book ->
                    val kind = if (book.isComic) "Comic" else listOfNotNull("Book", book.author).joinToString(" · ")
                    ResumeRow(book.title, kind, percentRead(book), onClick = { onBook(book) }) {
                        Cover(book, library, Modifier.width(44.dp).clip(RoundedCornerShape(4.dp)))
                    }
                }
            }
        }
    }
}

@Composable
private fun ResumeRow(title: String, kind: String, place: String, onClick: () -> Unit, picture: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Continue", onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        picture()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(kind, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(place, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(painterResource(R.drawable.ic_play_arrow), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    }
}
