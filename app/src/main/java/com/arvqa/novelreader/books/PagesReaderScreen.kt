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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import com.arvqa.novelreader.data.BookMark
import com.arvqa.novelreader.reader.ReadAloud
import com.arvqa.novelreader.settings.PageTurn
import com.arvqa.novelreader.settings.Settings
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.readium.r2.shared.publication.Locator

private const val MAX_ZOOM = 5f

/** How long a zoomed page has to be still before it is drawn sharp. */
private const val SETTLE_MS = 200L

/**
 * The pages of [book], a PDF or a comic called [title], from the page [start]. They turn as
 * the pages of [BookReaderScreen] do, and two fingers make them larger. Each page shown is
 * saved in the [library] as the place in the book [bookId].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PagesReaderScreen(bookId: Long, title: String, book: PageBook, start: Int, library: BookLibrary, settings: Settings, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val activity = LocalActivity.current!!
    val scope = rememberCoroutineScope()
    val style = settings.bookStyle
    val isComic = book is ComicBook
    var showBars by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showStyle by remember { mutableStateOf(false) }
    // Forgotten once the controls close, as reading goes on from the new place.
    var returnTo by remember(showBars) { mutableStateOf<Locator?>(null) }
    val pages = remember(book) {
        TurnedPages(
            book, start, settings, scope, activity.window,
            onMiddleTap = { showBars = !showBars },
            hideControls = { showBars.also { showBars = false } },
        )
    }
    val page = pages.page
    val places = remember(book) { List(book.pageCount) { pagePlace(it, book.pageCount) } }
    LaunchedEffect(page) { library.savePlace(bookId, places[page], "Page ${page + 1}") }

    fun jump(to: Locator) {
        returnTo = returnTo ?: places[pages.page]
        pages.show(pageAt(to))
    }

    val marks by remember(bookId) { library.shelf.marks(bookId) }.collectAsState(emptyList())
    val bookmark = marks.firstOrNull { mark -> placeFrom(mark.place)?.let(::pageAt) == page }
    val search = remember(book) { BookSearch(scope) { textIn(book, it) } }
    // The words last searched for, marked on the pages until the controls close.
    var found by remember(showBars) { mutableStateOf<String?>(null) }

    // Read aloud, which goes on when the book closes. The screen follows it to the next page.
    val spokenFrom = ReadAloud.chapter?.url?.takeIf { it.startsWith(spokenUrl(bookId, 0).dropLast(1)) }?.substringAfterLast('/')?.toIntOrNull()
    val speaking = spokenFrom != null && ReadAloud.playing
    var spoken by remember(book) { mutableStateOf<Spoken?>(null) }
    LaunchedEffect(book, spokenFrom) {
        if (spokenFrom != null && spoken?.chapter?.url != spokenUrl(bookId, spokenFrom)) spoken = spokenPages(book, bookId, spokenFrom, title)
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
        if (spokenPage == page && chapter != null) return ReadAloud.play(activity, chapter, ReadAloud.paragraph, saveProgress = false)
        scope.launch {
            val text = spokenPages(book, bookId, page, title)
            if (text == null) {
                Toast.makeText(activity, "There is no text to read here", Toast.LENGTH_SHORT).show()
                return@launch
            }
            spoken = text
            followed = page
            ReadAloud.play(activity, text.chapter, 0, saveProgress = false)
        }
    }

    Brightness(activity.window, style.brightness)
    KeepScreenOn(settings)
    VolumeKeys(pages, settings, pages::turn)
    BackHandler(onBack = onClose)
    BackHandler(enabled = showBars) { showBars = false }

    // Comics keep their own colours.
    val paper = if (isComic) Color.Black else style.theme.paper
    Surface(modifier.fillMaxSize(), color = paper) {
        Box(
            Modifier
                .fillMaxSize()
                .clipToBounds()
                .onSizeChanged { pages.size = it }
                .pointerInput(pages) { pages.gestures(this) },
        ) {
            PagePicture(pages, found, if (isComic) BookTheme.Light else style.theme)
            pages.curler.curl?.let {
                if (it.slide) PageSlideOverlay(it, Modifier.fillMaxSize()) else PageCurlOverlay(it, paper, Modifier.fillMaxSize())
            }
        }
        // Over the page, so showing them doesn't move it.
        if (showBars) {
            Bars(
                title = title,
                place = places[page],
                positions = places,
                chapterOf = { "Page ${pageAt(it) + 1}" },
                bookmarked = bookmark != null,
                returnTo = returnTo,
                onClose = onClose,
                onContents = { showBookmarks = true },
                onBookmark = {
                    if (bookmark != null) library.edit { shelf.deleteMark(bookmark.id) }
                    else scope.launch {
                        val line = book.text(page).replace(Regex("\\s+"), " ").trim().take(120)
                        library.edit {
                            shelf.addMark(BookMark(bookId = bookId, place = places[page].toJSON().toString(), chapter = "Page ${page + 1}", text = line, color = null, createdAt = System.currentTimeMillis()))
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
                contents = "Bookmarks",
            )
        }
    }
    if (showBookmarks) {
        ModalBottomSheet(onDismissRequest = { showBookmarks = false }) {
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
    if (showStyle) BookStyleSheet(settings, onDismiss = { showStyle = false }, hasText = false, hasTheme = !isComic)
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

/** Which page of [book] shows and how large, and turning it. */
private class TurnedPages(
    val book: PageBook,
    start: Int,
    private val settings: Settings,
    scope: CoroutineScope,
    window: Window,
    private val onMiddleTap: () -> Unit,
    hideControls: () -> Boolean,
) {
    var page by mutableIntStateOf(start.coerceIn(0, book.pageCount - 1))
        private set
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
    }

    private fun go(forward: Boolean) = show(if (forward) page + 1 else page - 1)

    private fun canGo(forward: Boolean) = if (forward) page < book.pageCount - 1 else page > 0

    /** Turns the page as a tap or a volume key does. */
    fun turn(forward: Boolean) {
        if (!canGo(forward)) return
        if (settings.pageTurn == PageTurn.None) go(forward)
        else if (lift(forward)) curler.release(over = true)
    }

    /** Lifts the page to turn it. False when it doesn't follow the finger. */
    private fun lift(forward: Boolean) = settings.pageTurn != PageTurn.None && canGo(forward) &&
        curler.start(forward, toLeft = forward, slide = settings.pageTurn == PageTurn.Slide)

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
                    val pulled = ((if (swipe) -moved.x else moved.x) / size.width).coerceAtLeast(0f)
                    if (lifted) curler.drag(pulled)
                    if (up) {
                        val over = pulled > TURN_AFTER
                        if (lifted) curler.release(over)
                        else if (over && settings.pageTurn == PageTurn.None && canGo(swipe)) go(swipe)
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
                    forward = moved.x < 0
                    lifted = lift(forward)
                }
            }
        }
    }

    /** A tap [across] the page, from 0 to 1. */
    private fun tapped(across: Float) = when {
        !settings.pageTurning -> onMiddleTap()
        across < 1 / 3f -> turn(forward = false)
        across > 2 / 3f -> turn(forward = true)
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
