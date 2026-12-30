package com.arvqa.novelreader.reader

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arvqa.novelreader.books.pictureIn
import com.arvqa.novelreader.extract.ReaderBlock
import com.arvqa.novelreader.settings.ReaderTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The pictures shown last, by their addresses, so scrolling back doesn't load them again. */
private val shownPictures = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

/** Pictures this small, in pixels, count the page's visitors rather than show something. */
private const val TOO_SMALL = 8

private sealed interface Loaded {
    class Shown(val picture: Bitmap) : Loaded
    data object Failed : Loaded
}

/**
 * A chapter's [picture], which [load] gets. A tap [onOpen]s it on the whole screen, or only one
 * in its middle with [middleOnly], where the sides turn the page.
 */
@Composable
internal fun ChapterPicture(picture: ReaderBlock.Picture, load: suspend (address: String) -> ByteArray?, theme: ReaderTheme, middleOnly: Boolean, onOpen: (Bitmap) -> Unit) {
    val width = LocalResources.current.displayMetrics.widthPixels
    var tries by remember(picture) { mutableIntStateOf(0) }
    val loaded by produceState(shownPictures.get(picture.url)?.let { Loaded.Shown(it) } as Loaded?, picture, tries) {
        if (value is Loaded.Shown) return@produceState
        value = null
        value = withContext(Dispatchers.IO) { load(picture.url)?.let { pictureIn(it, width) } }?.let {
            shownPictures.put(picture.url, it)
            Loaded.Shown(it)
        } ?: Loaded.Failed
    }
    val open by rememberUpdatedState(onOpen)
    val modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)
    when (val now = loaded) {
        null -> Box(modifier.height(160.dp), contentAlignment = Alignment.Center) { LinearProgressIndicator(color = theme.accent, trackColor = theme.muted) }
        Loaded.Failed -> Text(
            picture.alt.ifEmpty { "A picture is missing here" } + "\nTap to load it again",
            fontSize = 14.sp,
            fontStyle = FontStyle.Italic,
            textAlign = TextAlign.Center,
            modifier = modifier.clickable { tries++ }.padding(12.dp),
        )
        is Loaded.Shown -> if (now.picture.width > TOO_SMALL && now.picture.height > TOO_SMALL) {
            Box(modifier, contentAlignment = Alignment.Center) {
                Image(
                    now.picture.asImageBitmap(),
                    contentDescription = picture.alt.ifEmpty { "Picture" },
                    contentScale = ContentScale.FillWidth,
                    // Small ones, such as a drawn scene break, aren't blown up over the whole width.
                    modifier = Modifier.widthIn(max = now.picture.width.dp).fillMaxWidth().pointerInput(middleOnly, now) {
                        detectTapGestures { if (!middleOnly || it.x > size.width / 3f && it.x < size.width * 2 / 3f) open(now.picture) }
                    },
                )
            }
        }
    }
}

/** A [table], with each cell drawn by [cell] from its characters in the table's text. A wide one scrolls sideways. */
@Composable
internal fun ChapterTable(table: ReaderBlock.Table, theme: ReaderTheme, modifier: Modifier, cell: @Composable (IntRange) -> Unit) {
    val columns = table.rows.maxOf { it.size }
    val wide = columns > 4
    val starts = remember(table) { cellStarts(table) }
    Column((if (wide) modifier.horizontalScroll(rememberScrollState()) else modifier).padding(bottom = 14.dp).border(1.dp, theme.muted)) {
        table.rows.forEachIndexed { r, row ->
            Row(Modifier.height(IntrinsicSize.Min)) {
                repeat(columns) { c ->
                    Box((if (wide) Modifier.width(120.dp) else Modifier.weight(1f)).fillMaxHeight().border(0.5.dp, theme.muted).padding(8.dp)) {
                        row.getOrNull(c)?.let { cell(starts[r][c] until starts[r][c] + it.length) }
                    }
                }
            }
        }
    }
}

/** Where each cell of [table] starts in its text. */
internal fun cellStarts(table: ReaderBlock.Table): List<List<Int>> {
    var at = 0
    return table.rows.map { row ->
        row.map { cell -> at.also { at += cell.length + 2 } }.also { at -= 1 }
    }
}
