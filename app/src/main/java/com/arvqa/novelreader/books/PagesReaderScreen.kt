package com.arvqa.novelreader.books

import android.graphics.Bitmap
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.arvqa.novelreader.data.BookMark
import com.arvqa.novelreader.incognito.LocalMode
import com.arvqa.novelreader.reader.AloudBar
import com.arvqa.novelreader.reader.ReadAloud
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.stats.PAGE_MS
import com.arvqa.novelreader.stats.PagesSeen
import com.arvqa.novelreader.stats.ReadItem
import com.arvqa.novelreader.stats.leftInPages
import com.arvqa.novelreader.stats.rememberPace
import com.arvqa.novelreader.stats.timeFor
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.readium.r2.shared.publication.Locator

/** How long a zoomed page has to be still before it is drawn sharp. */
private const val SETTLE_MS = 200L

/** The [chapter] that shows of a comic with a file for each of its [chapters]. [open] goes to a place in another. */
class OpenChapter(val chapter: ComicChapter, val chapters: List<ComicChapter>, val open: (Locator) -> Unit)

/**
 * The pages of [book], a PDF or a comic that [item] names, from the place [start] in it. They turn
 * as the pages of [BookReaderScreen] do, and two fingers make them larger. Each page shown is
 * saved in the [library] as the place in the book [bookId]. A comic is read in a [direction], which
 * [onDirection] changes. When it has a file for each chapter, [book] is one chapter, which [part] says.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PagesReaderScreen(
    bookId: Long,
    item: ReadItem,
    book: PageBook,
    start: Locator?,
    library: BookLibrary,
    settings: Settings,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    direction: ComicDirection? = null,
    onDirection: (ComicDirection) -> Unit = {},
    part: OpenChapter? = null,
) {
    val activity = LocalActivity.current!!
    val scope = rememberCoroutineScope()
    val style = settings.bookStyle
    val theme = style.colors(LocalMode.current.dark)
    val isComic = direction != null
    val chapter = part?.chapter
    var showBars by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showStyle by remember { mutableStateOf(false) }
    // Forgotten once the controls close, as reading goes on from the new place.
    var returnTo by remember(showBars) { mutableStateOf<Locator?>(null) }
    // The first page of the next chapter, or the last of the one before. Null at the ends of the comic.
    fun beyond(forward: Boolean): Locator? {
        val other = part?.chapters?.getOrNull(part.chapter.index + if (forward) 1 else -1) ?: return null
        return if (forward) pagePlace(0, 1, chapter = other) else pagePlace(Int.MAX_VALUE - 1, Int.MAX_VALUE, chapter = other)
    }
    val pages = remember(book) {
        TurnedPages(
            book, start, settings, scope, activity.window,
            onMiddleTap = { showBars = !showBars },
            hideControls = { showBars.also { showBars = false } },
            onEnd = { forward -> beyond(forward)?.let { part?.open?.invoke(it) } },
        )
    }
    SideEffect { pages.rightToLeft = direction == ComicDirection.RightToLeft }
    val page = pages.page
    val places = remember(book) { List(book.pageCount) { pagePlace(it, book.pageCount, chapter = chapter) } }
    LaunchedEffect(page, pages.within) {
        library.savePlace(bookId, pagePlace(page, book.pageCount, chapter = chapter, within = pages.within), pageName(page, chapter?.name))
    }

    // Reading stats: the pages the reader stays on, and how long the rest takes.
    val stats = library.stats
    val seen = remember(book) { PagesSeen() }
    LaunchedEffect(page) {
        delay(PAGE_MS)
        stats.read(seen.at(page))
        if (page != book.pageCount - 1) return@LaunchedEffect
        if (chapter != null) stats.finish(item, "${item.item}/${chapter.name}")
        if (beyond(forward = true) == null) stats.finish(item, item.item, whole = true)
    }
    val pace = rememberPace(stats, item)

    fun jump(to: Locator) {
        if (part != null && chapterAt(to, part.chapters) != part.chapter.index) return part.open(to)
        returnTo = returnTo ?: places[pages.page]
        pages.show(pageAt(to))
    }

    val marks by remember(bookId) { library.shelf.marks(bookId) }.collectAsState(emptyList())
    val bookmark = marks.firstOrNull { mark -> placeFrom(mark.place)?.let { it.title == chapter?.name && pageAt(it) == page } == true }
    val search = remember(book) { BookSearch(scope) { textIn(book, it) } }
    // The words last searched for, marked on the pages until the controls close.
    var found by remember(showBars) { mutableStateOf<String?>(null) }

    // Read aloud, which goes on when the book closes. The screen follows it to the next page.
    // Where it was stays known after it stops, for a screen that was off to catch up.
    val spokenFrom = ReadAloud.last?.url?.takeIf { it.startsWith(spokenUrl(bookId, 0).dropLast(1)) }?.substringAfterLast('/')?.toIntOrNull()
    val readingThis = spokenFrom != null && ReadAloud.chapter != null
    val speaking = readingThis && ReadAloud.playing
    var spoken by remember(book) { mutableStateOf<Spoken?>(null) }
    LaunchedEffect(book, spokenFrom) {
        if (spokenFrom != null && spoken?.chapter?.url != spokenUrl(bookId, spokenFrom)) spoken = spokenPages(book, bookId, spokenFrom, item.title)
    }
    val spokenPage = spoken?.takeIf { spokenFrom != null && it.chapter.url == spokenUrl(bookId, spokenFrom) }?.places?.getOrNull(ReadAloud.paragraph)?.let(::pageAt)
    var followed by remember(book) { mutableStateOf<Int?>(null) }
    LaunchedEffect(spokenPage) {
        if (spokenPage == null) return@LaunchedEffect
        // Another page the reader went to meanwhile stays on screen, and so does the place a book opens at.
        if ((speaking || followed != null) && (followed ?: pages.page) == pages.page) pages.show(spokenPage)
        followed = spokenPage
    }
    fun readAloud() {
        if (speaking) return ReadAloud.pause(activity)
        if (readingThis && spokenPage == page) return ReadAloud.resume(activity)
        scope.launch {
            val text = spokenPages(book, bookId, page, item.title)
            if (text == null) {
                Toast.makeText(activity, "There is no text to read here", Toast.LENGTH_SHORT).show()
                return@launch
            }
            spoken = text
            followed = page
            ReadAloud.play(activity, text.chapter, 0, bookAloud(library, bookId, item, text, chapters = false))
        }
    }

    Brightness(activity.window, style.brightness)
    KeepScreenOn(settings)
    VolumeKeys(pages, settings, pages::turn)
    BackHandler(onBack = onClose)
    BackHandler(enabled = showBars) { showBars = false }

    // Comics keep their own colours.
    val paper = if (isComic) Color.Black else theme.paper
    val showLine = settings.bookProgress && !isComic && book.pageCount > 1
    Surface(modifier.fillMaxSize(), color = paper) {
        if (showLine) {
            Box(contentAlignment = Alignment.BottomCenter) {
                ProgressLine(percentAt(page, book.pageCount), "${page + 1} of ${book.pageCount}", pace?.let { "${timeFor(book.pageCount - page, it)} left" }, theme)
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .padding(bottom = if (showLine) PROGRESS_LINE else 0.dp)
                .clipToBounds()
                .onSizeChanged { pages.size = it }
                .pointerInput(pages, direction == ComicDirection.Webtoon) {
                    // A webtoon scrolls by itself.
                    if (direction == ComicDirection.Webtoon) detectTapGestures { showBars = !showBars } else pages.gestures(this)
                },
        ) {
            if (direction == ComicDirection.Webtoon) WebtoonPages(pages, next = beyond(forward = true)?.title)
            else PagePicture(pages, found, if (isComic) BookTheme.Light else theme)
            pages.curler.curl?.let {
                if (it.slide) PageSlideOverlay(it, Modifier.fillMaxSize()) else PageCurlOverlay(it, paper, Modifier.fillMaxSize())
            }
        }
        // Over the page, so showing them doesn't move it.
        if (showBars) {
            Bars(
                title = item.title,
                place = places[page],
                positions = places,
                chapterOf = { pageName(pageAt(it), chapter?.name) },
                bookmarked = bookmark != null,
                returnTo = returnTo,
                onClose = onClose,
                onContents = { showBookmarks = true },
                onBookmark = {
                    if (bookmark != null) library.edit { shelf.deleteMark(bookmark.id) }
                    else scope.launch {
                        val line = book.text(page).replace(Regex("\\s+"), " ").trim().take(120)
                        library.edit {
                            shelf.addMark(BookMark(bookId = bookId, place = places[page].toJSON().toString(), chapter = pageName(page, chapter?.name), text = line, color = null, createdAt = System.currentTimeMillis()))
                        }
                    }
                },
                onSearch = if (book.hasText) ({ showSearch = true }) else null,
                speaking = speaking,
                onReadAloud = if (book.hasText) ::readAloud else null,
                aloud = { if (readingThis) AloudBar(settings) },
                onStyle = { showStyle = true },
                onGo = ::jump,
                onReturn = {
                    returnTo?.let { pages.show(pageAt(it)) }
                    returnTo = null
                },
                contents = if (part == null) "Bookmarks" else "Contents",
                direction = direction,
                left = { at -> pace?.let { pace -> leftInPages(book.pageCount, at, part?.let { it.chapters.size - 1 - it.chapter.index }, pace) } },
            )
        }
    }
    if (showBookmarks) {
        // The chapters come first, when there are any.
        var onMarks by remember { mutableStateOf(part == null) }
        ModalBottomSheet(onDismissRequest = { showBookmarks = false }) {
            if (part != null) {
                PrimaryTabRow(selectedTabIndex = if (onMarks) 1 else 0) {
                    Tab(selected = !onMarks, onClick = { onMarks = false }, text = { Text("Chapters") })
                    Tab(selected = onMarks, onClick = { onMarks = true }, text = { Text("Bookmarks") })
                }
                if (!onMarks) {
                    ChapterList(part) {
                        showBookmarks = false
                        if (it.index != part.chapter.index) part.open(pagePlace(0, 1, chapter = it))
                    }
                    return@ModalBottomSheet
                }
            }
            MarkList(
                marks,
                "Pages you bookmark in this book show up here.",
                onPick = { mark ->
                    placeFrom(mark.place)?.let(::jump)
                    showBookmarks = false
                },
                onDelete = { library.edit { shelf.deleteMark(it.id) } },
                titleOf = { it.chapter },
            )
        }
    }
    if (showSearch) {
        BookSearchSheet(
            search,
            chapterOf = { "Page ${pageAt(it) + 1}" },
            onPick = {
                jump(it)
                found = it.text.highlight
                showSearch = false
            },
            onDismiss = { showSearch = false },
        )
    }
    if (showStyle) BookStyleSheet(settings, onDismiss = { showStyle = false }, hasText = false, hasTheme = !isComic, direction = direction, onDirection = onDirection)
}

/** The chapters of a comic, scrolled to the one that shows, which is marked. */
@Composable
private fun ChapterList(part: OpenChapter, onPick: (ComicChapter) -> Unit) {
    LazyColumn(state = rememberLazyListState(part.chapter.index)) {
        items(part.chapters) { chapter ->
            val current = chapter.index == part.chapter.index
            Text(
                chapter.name,
                fontWeight = if (current) FontWeight.Bold else null,
                color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth().clickable { onPick(chapter) }.padding(horizontal = 24.dp, vertical = 14.dp),
            )
            HorizontalDivider()
        }
    }
}

/** The page shown of [pages], with the [found] words marked, in the colours of [theme]. */
@Composable
private fun PagePicture(pages: TurnedPages, found: String?, theme: BookTheme) {
    val size = pages.size
    val page = pages.page
    val zoom = pages.zoom
    // This page and the ones beside it, ready for a turn. Null for one that can't be drawn.
    val pictures = remember(pages, size, found) { mutableStateMapOf<Int, Bitmap?>() }
    LaunchedEffect(pictures, page) {
        if (size == IntSize.Zero) return@LaunchedEffect
        pictures.keys.filter { abs(it - page) > 1 }.forEach(pictures::remove)
        listOf(page, page + 1, page - 1).filter { it in 0 until pages.book.pageCount && it !in pictures }.forEach {
            pictures[it] = pages.book.draw(it, size.width, size.height, find = found)
        }
    }
    // The page as zoomed, drawn sharp once the fingers rest.
    var sharp by remember(pictures, page) { mutableStateOf<Pair<Zoom, Bitmap>?>(null) }
    LaunchedEffect(pictures, page, zoom) {
        if (zoom.scale == 1f) return@LaunchedEffect
        delay(SETTLE_MS)
        sharp = pages.book.draw(page, size.width, size.height, zoom, found)?.let { zoom to it }
    }
    val colors = remember(theme) { colorsOf(theme) }
    AndroidView(
        factory = { context ->
            ImageView(context).apply {
                scaleType = ImageView.ScaleType.MATRIX
                pages.view = this
            }
        },
        modifier = Modifier.fillMaxSize(),
        update = { view ->
            val zoomed = sharp?.takeIf { it.first == zoom }?.second
            val picture = zoomed ?: pictures[page]
            // A page being drawn again, as with words marked, stays until that is done.
            if (picture != null || view.tag != page) view.setImageBitmap(picture)
            view.tag = page
            view.contentDescription = "Page ${page + 1}"
            view.colorFilter = colors
            view.imageMatrix = Matrix().apply {
                if (zoomed == null) {
                    setScale(zoom.scale, zoom.scale)
                    postTranslate(zoom.x, zoom.y)
                }
            }
        },
    )
    if (page in pictures && pictures[page] == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("This page can't be shown", color = theme.ink) }
    }
}

/** Turns white into the paper of [theme] and black into its ink. Null for Light, which leaves the page as it is. */
private fun colorsOf(theme: BookTheme): ColorMatrixColorFilter? {
    if (theme == BookTheme.Light) return null
    val (paper, ink) = theme.paper to theme.ink
    return ColorMatrixColorFilter(
        ColorMatrix(
            floatArrayOf(
                paper.red - ink.red, 0f, 0f, 0f, ink.red * 255,
                0f, paper.green - ink.green, 0f, 0f, ink.green * 255,
                0f, 0f, paper.blue - ink.blue, 0f, ink.blue * 255,
                0f, 0f, 0f, 1f, 0f,
            ),
        ),
    )
}
