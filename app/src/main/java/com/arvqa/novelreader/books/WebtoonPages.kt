package com.arvqa.novelreader.books

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The pages under each other, as wide as the screen, to scroll through. Scrolling the last one away goes on to the [next] chapter, if there is one. */
@Composable
internal fun WebtoonPages(pages: TurnedPages, next: String?) {
    val size = pages.size
    val sizes by produceState<List<IntSize?>?>(null, pages) { value = List(pages.book.pageCount) { pages.book.size(it) } }
    val pieces = remember(sizes, size) { if (size == IntSize.Zero) null else sizes?.let { all -> strips(all.map { it?.run { width to height } }, size.width, size.height) } }
    if (pieces == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val list = rememberLazyListState()
    LaunchedEffect(pieces, pages.asked) {
        val (at, offset) = stripAt(pieces, pages.page, pages.within)
        list.scrollToItem(at, offset)
        // Where scrolling stops is the place, and so is each new page on the way there.
        snapshotFlow { Triple(list.firstVisibleItemIndex, list.isScrollInProgress, list.canScrollForward) }.collect { (index, scrolling, more) ->
            if (next != null && index == pieces.size) return@collect
            val (page, within) = placeAt(pieces, index.coerceIn(pieces.indices), list.firstVisibleItemScrollOffset)
            val last = pages.book.pageCount - 1
            // The last page may be too short to get to the top.
            if (!more && page != last) pages.scrolledTo(last, 0.0)
            else if (!scrolling || page != pages.page) pages.scrolledTo(page, within)
        }
    }
    LaunchedEffect(pieces) {
        if (next == null) return@LaunchedEffect
        snapshotFlow { list.firstVisibleItemIndex }.first { it == pieces.size }
        pages.turnOver(forward = true)
    }
    val scope = rememberCoroutineScope()
    DisposableEffect(pages, list) {
        pages.scroll = { forward ->
            if (if (forward) list.canScrollForward else list.canScrollBackward) {
                scope.launch { list.animateScrollBy(pages.size.height * (if (forward) SCROLL_BY else -SCROLL_BY)) }
                true
            } else {
                false
            }
        }
        onDispose { pages.scroll = null }
    }
    LazyColumn(Modifier.fillMaxSize(), state = list) {
        items(pieces) { StripPicture(pages.book, it, size.width) }
        item {
            // As high as the screen before another chapter, so the last page can be read to its end first.
            Box(Modifier.fillMaxWidth().then(if (next == null) Modifier else Modifier.fillParentMaxHeight()).padding(32.dp), contentAlignment = Alignment.TopCenter) {
                Text(if (next == null) "The end" else "Next: $next", color = Color.White)
            }
        }
    }
}

/** How much of the screen a volume key scrolls a webtoon. */
private const val SCROLL_BY = 0.8f

@Composable
private fun StripPicture(book: PageBook, strip: Strip, width: Int) {
    // Null until it is drawn, with whether it can't be.
    val drawn by produceState<Pair<Bitmap?, Boolean>?>(null, book, strip) {
        value = (if (strip.rows == 0) null else book.strip(strip.page, strip.top, strip.rows, width)).let { it to (it == null) }
    }
    Box(Modifier.fillMaxWidth().height(with(LocalDensity.current) { strip.height.toDp() }), contentAlignment = Alignment.Center) {
        drawn?.first?.let {
            Image(it.asImageBitmap(), contentDescription = "Page ${strip.page + 1}", contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        }
        if (drawn?.second == true) Text("This page can't be shown", color = Color.White)
    }
}
