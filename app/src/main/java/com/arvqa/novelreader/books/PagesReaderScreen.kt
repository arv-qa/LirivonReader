package com.arvqa.novelreader.books

import android.graphics.Bitmap
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.view.View
import android.view.Window
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.arvqa.novelreader.data.BookMark
import com.arvqa.novelreader.reader.ReadAloud
import com.arvqa.novelreader.settings.PageTurn
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.stats.PAGE_MS
import com.arvqa.novelreader.stats.PagesSeen
import com.arvqa.novelreader.stats.ReadItem
import com.arvqa.novelreader.stats.leftInPages
import com.arvqa.novelreader.stats.rememberPace
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.readium.r2.shared.publication.Locator

private const val MAX_ZOOM = 5f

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
    val theme = style.colors(isSystemInDarkTheme())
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
    val spokenFrom = ReadAloud.chapter?.url?.takeIf { it.startsWith(spokenUrl(bookId, 0).dropLast(1)) }?.substringAfterLast('/')?.toIntOrNull()
    val speaking = spokenFrom != null && ReadAloud.playing
    var spoken by remember(book) { mutableStateOf<Spoken?>(null) }
    LaunchedEffect(book, spokenFrom) {
        if (spokenFrom != null && spoken?.chapter?.url != spokenUrl(bookId, spokenFrom)) spoken = spokenPages(book, bookId, spokenFrom, item.title)
    }
    val spokenPage = if (spokenFrom == null) null else spoken?.places?.getOrNull(ReadAloud.paragraph)?.let(::pageAt)
    var followed by remember(book) { mutableStateOf<Int?>(null) }
    LaunchedEffect(spokenPage) {
        // Another page the reader went to meanwhile stays on screen.
        if (speaking && spokenPage != null && (followed ?: pages.page) == pages.page) pages.show(spokenPage)
        followed = spokenPage
    }
    fun readAloud() {
        val chapter = ReadAloud.chapter
        if (speaking) return ReadAloud.pause(activity)
        if (spokenPage == page && chapter != null) return ReadAloud.play(activity, chapter, ReadAloud.paragraph, saveProgress = false, item)
        scope.launch {
            val text = spokenPages(book, bookId, page, item.title)
            if (text == null) {
                Toast.makeText(activity, "There is no text to read here", Toast.LENGTH_SHORT).show()
                return@launch
            }
            spoken = text
            followed = page
            ReadAloud.play(activity, text.chapter, 0, saveProgress = false, item)
        }
    }

    Brightness(activity.window, style.brightness)
    KeepScreenOn(settings)
    VolumeKeys(pages, settings, pages::turn)
    BackHandler(onBack = onClose)
    BackHandler(enabled = showBars) { showBars = false }

    // Comics keep their own colours.
    val paper = if (isComic) Color.Black else theme.paper
    Surface(modifier.fillMaxSize(), color = paper) {
        Box(
            Modifier
                .fillMaxSize()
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

/** The pages under each other, as wide as the screen, to scroll through. Scrolling the last one away goes on to the [next] chapter, if there is one. */
@Composable
private fun WebtoonPages(pages: TurnedPages, next: String?) {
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

/** Which page of [book] shows and how large, and turning it. [onEnd] is called for a turn past its last or first page. */
private class TurnedPages(
    val book: PageBook,
    start: Locator?,
    private val settings: Settings,
    scope: CoroutineScope,
    window: Window,
    private val onMiddleTap: () -> Unit,
    hideControls: () -> Boolean,
    private val onEnd: (forward: Boolean) -> Unit,
) {
    var page by mutableIntStateOf((start?.let(::pageAt) ?: 0).coerceIn(0, book.pageCount - 1))
        private set

    /** How far through the page a webtoon is scrolled, from 0 to 1. */
    var within by mutableDoubleStateOf(start?.locations?.progression ?: 0.0)
        private set

    /** Changes when a page is asked for, which a webtoon then scrolls to. */
    var asked by mutableIntStateOf(0)
        private set

    /** Scrolls a webtoon forward or back. False when it is at that end. Null for pages that turn. */
    var scroll: ((forward: Boolean) -> Boolean)? = null

    /** The next page is to the left. */
    var rightToLeft = false
    var zoom by mutableStateOf(Zoom())
        private set
    private var room by mutableStateOf(IntSize.Zero)

    /** The size of the screen for a page. */
    var size: IntSize
        get() = room
        set(value) {
            room = value
            zoom = Zoom()
        }

    /** What shows the page. */
    lateinit var view: View

    val curler = PageCurler(scope, window, view = { view }, go = ::go, hideControls = hideControls)

    fun show(page: Int) {
        zoom = Zoom()
        this.page = page.coerceIn(0, book.pageCount - 1)
        within = 0.0
        asked++
    }

    /** A webtoon was scrolled to [within] this [page]. */
    fun scrolledTo(page: Int, within: Double) {
        this.page = page
        this.within = within
    }

    /** Goes on past the end of the pages. */
    fun turnOver(forward: Boolean) = onEnd(forward)

    private fun go(forward: Boolean) = show(if (forward) page + 1 else page - 1)

    private fun canGo(forward: Boolean) = if (forward) page < book.pageCount - 1 else page > 0

    /** Turns the page as a tap or a volume key does. */
    fun turn(forward: Boolean) {
        scroll?.let { return if (it(forward)) Unit else onEnd(forward) }
        if (!canGo(forward)) return onEnd(forward)
        if (settings.pageTurn == PageTurn.None) go(forward)
        else if (lift(forward)) curler.release(over = true)
    }

    /** Lifts the page to turn it. False when it doesn't follow the finger. */
    private fun lift(forward: Boolean) = settings.pageTurn != PageTurn.None && canGo(forward) &&
        curler.start(forward, toLeft = forward != rightToLeft, slide = settings.pageTurn == PageTurn.Slide)

    /** A tap or a swipe turns the page, two fingers zoom it, and one finger moves a zoomed page around. */
    suspend fun gestures(scope: PointerInputScope) = with(scope) {
        awaitEachGesture {
            val down = awaitFirstDown()
            var zooming = false
            var forward: Boolean? = null
            var lifted = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.first()
                val moved = change.position - down.position
                val up = event.changes.none { it.pressed }
                val swipe = forward
                if (swipe != null) {
                    // How far it went the way it started; going back counts for nothing.
                    val pulled = ((if (swipe != rightToLeft) -moved.x else moved.x) / size.width).coerceAtLeast(0f)
                    if (lifted) curler.drag(pulled)
                    if (up) {
                        val over = pulled > TURN_AFTER
                        if (lifted) curler.release(over)
                        else if (over && !canGo(swipe)) onEnd(swipe)
                        else if (over && settings.pageTurn == PageTurn.None) go(swipe)
                        return@awaitEachGesture
                    }
                } else if (zooming || event.changes.size > 1) {
                    zooming = true
                    if (up) return@awaitEachGesture
                    val center = event.calculateCentroid()
                    if (center.isSpecified) zoom = zoomed(zoom, event.calculateZoom(), center, event.calculatePan(), room)
                } else if (moved.getDistance() <= viewConfiguration.touchSlop) {
                    if (!up) continue
                    if (change.uptimeMillis - down.uptimeMillis <= viewConfiguration.longPressTimeoutMillis) tapped(down.position.x / size.width)
                    return@awaitEachGesture
                } else if (zoom.scale > 1f) {
                    zooming = true
                } else {
                    if (up || abs(moved.x) <= abs(moved.y)) return@awaitEachGesture
                    forward = (moved.x < 0) != rightToLeft
                    lifted = lift(forward)
                }
            }
        }
    }

    /** A tap [across] the page, from 0 to 1. */
    private fun tapped(across: Float) = when {
        !settings.pageTurning -> onMiddleTap()
        across < 1 / 3f -> turn(forward = rightToLeft)
        across > 2 / 3f -> turn(forward = !rightToLeft)
        else -> onMiddleTap()
    }
}

/** [now] made [times] larger around [center] and moved by [pan], without leaving the edges of a page of [size]. */
internal fun zoomed(now: Zoom, times: Float, center: Offset, pan: Offset, size: IntSize): Zoom {
    val scale = (now.scale * times).coerceIn(1f, MAX_ZOOM)
    // The point under the fingers stays there.
    fun moved(from: Float, center: Float, pan: Float, length: Int) =
        (center - (center - pan - from) * scale / now.scale).coerceIn(length * (1 - scale), 0f)
    return Zoom(scale, moved(now.x, center.x, pan.x, size.width), moved(now.y, center.y, pan.y, size.height))
}
