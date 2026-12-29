package com.arvqa.novelreader.novels

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.books.decode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val TILE_COLORS = listOf(0xFF24404E, 0xFF5B2333, 0xFF2D2A55, 0xFF455F3F, 0xFF4A6B8A, 0xFF6B4A2B).map(::Color)

/** The novel's cover, or its [NovelTile] while there is none. A cover shown [large] is read at its full size. */
@Composable
internal fun NovelCover(item: ShelfItem, modifier: Modifier = Modifier, letter: TextStyle = MaterialTheme.typography.titleLarge, large: Boolean = false) {
    val app = LocalContext.current.applicationContext
    val novel = item.counts?.novel
    // Keyed by when it was saved, so a new one shows at once.
    val cover by produceState<ImageBitmap?>(null, novel?.id, novel?.coverAt) {
        value = if (novel?.coverAt == null) null else withContext(Dispatchers.IO) { decode(novelCover(app, novel.id), large) }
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
