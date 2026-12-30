package com.arvqa.novelreader.books

import android.graphics.Bitmap
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.FragmentManager
import com.arvqa.novelreader.R
import com.arvqa.novelreader.data.BookMark
import com.arvqa.novelreader.incognito.LocalMode
import com.arvqa.novelreader.lookup.rememberLookUp
import com.arvqa.novelreader.reader.AloudBar
import com.arvqa.novelreader.reader.ReadAloud
import com.arvqa.novelreader.settings.PageTurn
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.stats.PAGE_MS
import com.arvqa.novelreader.stats.PagesSeen
import com.arvqa.novelreader.stats.ReadItem
import com.arvqa.novelreader.stats.leftInBook
import com.arvqa.novelreader.stats.leftInChapter
import com.arvqa.novelreader.stats.rememberPace
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Layout
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.positions

private const val PAGES_TAG = "book_pages"
private const val FOUND_COLOR = 0xFFE65100.toInt()
private const val SPOKEN_COLOR = 0xFF90A4AE.toInt()
private const val PICTURE_WIDTH = 1600

/** Pages that stop again this soon would go on doing so. */
internal const val LOST_AGAIN_MS = 20_000L

/**
 * Runs [restore], which brings back the activity's Fragments after Android closed the app,
 * and drops the book pages among them: they can't be shown again without their open book.
 */
@OptIn(ExperimentalReadiumApi::class)
fun dropRestoredBookPages(fragments: FragmentManager, restore: () -> Unit) {
    fragments.fragmentFactory = EpubNavigatorFragment.createDummyFactory()
    restore()
    fragments.findFragmentByTag(PAGES_TAG)?.let { fragments.beginTransaction().remove(it).commitNowAllowingStateLoss() }
}

/**
 * The pages of [book], turned by a swipe or a tap on the left or right third, the way
 * [settings] says, from [start] or the first page. A tap in the middle shows or hides the
 * controls, or a picture on its own. Each page shown is saved in the [library] as the place in the book [bookId].
 * [onLink] opens a web link. [item] names the book, and has the reader's own title for it.
 */
@Composable
fun BookReaderScreen(
    bookId: Long,
    item: ReadItem,
    book: Publication,
    start: Locator?,
    library: BookLibrary,
    settings: Settings,
    onLink: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activity = LocalActivity.current as FragmentActivity
    val scope = rememberCoroutineScope()
    val openLink by rememberUpdatedState(onLink)
    val close by rememberUpdatedState(onClose)
    val style = settings.bookStyle
    val colors = style.colors(LocalMode.current.dark)
    var showBars by remember { mutableStateOf(false) }
    var showContents by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Long?>(null) }
    var showStyle by remember { mutableStateOf(false) }
    var picture by remember { mutableStateOf<Bitmap?>(null) }
    // Forgotten once the controls close, as reading goes on from the new place.
    var returnTo by remember(showBars) { mutableStateOf<Locator?>(null) }
    // The page that the last link in the book left, until the reader goes back to it or closes the button for that.
    var linkFrom by remember(book) { mutableStateOf<Locator?>(null) }
    var note by remember(book) { mutableStateOf<Note?>(null) }
    val fileOf = remember(book) { filesOf(book) }
    val contents = remember(book) { contentsOf(book) }
    fun chapterOf(at: Locator) = contents.getOrNull(currentEntry(contents.map { it.file }, fileOf(at.href)))?.title
    fun mark(at: Locator, text: String, color: Int?) = library.edit {
        shelf.addMark(BookMark(bookId = bookId, place = at.toJSON().toString(), chapter = chapterOf(at), text = text, color = color, createdAt = System.currentTimeMillis()))
    }
    val lookUp = rememberLookUp()
    // The pages are made again when Android stops the process that draws them, at [lost], and for a new font.
    var from by remember(book) { mutableStateOf(start) }
    var lost by remember(book) { mutableStateOf<Long?>(null) }
    var remade by remember(book) { mutableIntStateOf(0) }
    val pages = remember(book, lost, remade) {
        BookPages(
            book, from, settings, library.fonts.names, colors, scope, activity.window,
            onLink = { openLink(it) },
            onMiddleTap = { showBars = !showBars },
            hideControls = { showBars.also { showBars = false } },
            onHighlight = { at, color -> mark(at, at.text.highlight.orEmpty().trim(), color) },
            onEditHighlight = { editing = it },
            onPicture = { link ->
                scope.launch {
                    picture = withContext(Dispatchers.IO) { book.get(link)?.let { picture(it, PICTURE_WIDTH) } }
                    if (picture == null) Toast.makeText(activity, "This picture can't be shown on its own", Toast.LENGTH_SHORT).show()
                }
            },
            onLookUp = lookUp,
            onNote = { note = it },
            onFollow = { link, left ->
                // A link to the file that the last one left goes back itself, as those of notes do.
                linkFrom = if (linkFrom == null) left else linkFrom?.takeIf { fileOf(it.href) != fileOf(link.url()) }
            },
        )
    }
    val place by pages.fragment.currentLocator.collectAsState()
    val positions by produceState(emptyList<Locator>(), book) { value = withContext(Dispatchers.IO) { book.positions() } }
    LaunchedEffect(pages) {
        pages.fragment.currentLocator.collect { if (!pages.isMoving) library.savePlace(bookId, it, chapterOf(it)) }
    }
    // Reading stats: the pages the reader stays on, and how long the rest takes.
    val stats = library.stats
    val seen = remember(book) { PagesSeen() }
    LaunchedEffect(place) {
        delay(PAGE_MS)
        if (pages.isMoving) return@LaunchedEffect
        place.locations.position?.let { stats.read(seen.at(it)) }
        if (pages.isAtEnd()) stats.finish(item, item.item, whole = true)
    }
    val pace = rememberPace(stats, item)
    val chapters by produceState(emptyList<Int>(), positions, contents) { value = withContext(Dispatchers.Default) { chaptersOf(book, contents, positions) } }
    val marks by remember(bookId) { library.shelf.marks(bookId) }.collectAsState(emptyList())
    LaunchedEffect(pages, marks) { pages.fragment.applyDecorations(decorations(marks), HIGHLIGHTS) }
    val search = remember(book) { BookSearch(scope) { textIn(book, it) } }
    // The result last opened, marked on its page until the controls close.
    var found by remember(showBars) { mutableStateOf<Locator?>(null) }
    LaunchedEffect(pages, found) {
        pages.fragment.applyDecorations(listOfNotNull(found?.let { Decoration("found", it, Decoration.Style.Underline(FOUND_COLOR)) }), "search")
    }
    // Read aloud, which goes on when the book closes: the paragraph being read is shaded and kept on screen.
    // Where it was stays known after it stops, for a screen that was off to catch up.
    val spokenFile = book.readingOrder.indices.firstOrNull { ReadAloud.last?.url == spokenUrl(bookId, it) }
    val readingThis = spokenFile != null && ReadAloud.chapter != null
    val speaking = readingThis && ReadAloud.playing
    var spoken by remember(book) { mutableStateOf<Spoken?>(null) }
    LaunchedEffect(book, spokenFile) {
        if (spokenFile != null && spoken?.chapter?.url != spokenUrl(bookId, spokenFile)) spoken = spokenText(book, bookId, spokenFile, null)
    }
    val spokenPlace = spoken?.takeIf { spokenFile != null && it.chapter.url == spokenUrl(bookId, spokenFile) }?.places?.getOrNull(ReadAloud.paragraph)
    LaunchedEffect(pages, spokenPlace, readingThis) {
        pages.fragment.applyDecorations(listOfNotNull(spokenPlace?.takeIf { readingThis }?.let { Decoration("spoken", it, Decoration.Style.Highlight(SPOKEN_COLOR)) }), "aloud")
    }
    // The paragraph the screen went to last.
    var followed by remember(book) { mutableStateOf<Locator?>(null) }
    LaunchedEffect(pages, spokenPlace) {
        if (spokenPlace == null || spokenPlace == followed) return@LaunchedEffect
        val file = fileOf(place.href)
        // Another chapter the reader went to meanwhile stays on screen, and so does the place a book opens at.
        if ((speaking || followed != null) && (file == spokenFile || file == followed?.let { fileOf(it.href) })) pages.fragment.go(spokenPlace)
        followed = spokenPlace
    }
    fun readAloud() {
        val file = fileOf(place.href)
        if (speaking) return ReadAloud.pause(activity)
        if (readingThis && spokenFile == file) return ReadAloud.resume(activity)
        scope.launch {
            val text = spokenText(book, bookId, file, chapterOf(place))
            if (text == null) {
                Toast.makeText(activity, "There is no text to read here", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val from = startOf(text.chapter.blocks.map { it.text }, pages.visibleText(), place.locations.progression ?: 0.0)
            spoken = text
            ReadAloud.play(activity, text.chapter, from, bookAloud(library, bookId, item, text, chapters = true))
        }
    }
    // The bookmark on this page, which the button removes.
    val bookmark = marks.firstOrNull { mark ->
        val at = if (mark.color == null) placeFrom(mark.place) else null
        at != null && at.href.isEquivalent(place.href) && isOnPage(at.locations.progression ?: 0.0, place.locations.progression ?: 0.0, pages.pageCount)
    }
    LaunchedEffect(pages, style, colors) { pages.show(style, colors) }
    Brightness(activity.window, style.brightness)
    KeepScreenOn(settings)
    VolumeKeys(pages, settings, pages::turn)
    BackHandler(onBack = onClose)
    BackHandler(enabled = showBars) { showBars = false }

    // The line fits in the margin under turned pages. Others go down to the edge, so it goes below them.
    val inMargin = !style.scroll && book.metadata.layout != Layout.FIXED
    val line = @Composable { modifier: Modifier ->
        val shown = if (pages.isMoving) pages.place else place
        val at = placeIn(positions, shown)
        ProgressLine(percentAt(at, positions.size), chapterOf(shown), pace?.let { leftInChapter(chapters, at, it) }, colors, modifier)
    }
    val showLine = settings.bookProgress && positions.size > 1
    Surface(modifier.fillMaxSize(), color = colors.paper) {
        if (showLine && !inMargin) Box(contentAlignment = Alignment.BottomCenter) { line(Modifier) }
        Box(
            Modifier
                .fillMaxSize()
                .padding(bottom = if (showLine && !inMargin) PROGRESS_LINE else 0.dp)
                .clipToBounds()
                .onSizeChanged { pages.resized(it) }
                .pointerInput(pages, settings.pageTurn, style.scroll) {
                    // Swipes are taken before Readium sees them, as it turns the page on any quick flick.
                    // It keeps those of a fixed-layout book, whose pages can be zoomed and moved around.
                    if (style.scroll || settings.pageTurn == PageTurn.Slide && book.metadata.layout == Layout.FIXED) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var toLeft: Boolean? = null
                        var turning = false
                        val finger = VelocityTracker()
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.first()
                            val moved = change.position - down.position
                            finger.addPosition(change.uptimeMillis, change.position)
                            if (toLeft == null) {
                                // A second finger, or a press held long enough to select text, is not a swipe.
                                val held = change.uptimeMillis - down.uptimeMillis > viewConfiguration.longPressTimeoutMillis
                                if (event.changes.size > 1 || held || !change.pressed) return@awaitEachGesture
                                if (moved.getDistance() <= viewConfiguration.touchSlop) continue
                                if (abs(moved.x) <= abs(moved.y)) return@awaitEachGesture
                                toLeft = moved.x < 0
                                turning = pages.startSwipe(toLeft)
                            }
                            event.changes.forEach { it.consume() }
                            // How far it went the way it started; going back counts for nothing.
                            val pulled = ((if (toLeft) -moved.x else moved.x) / size.width).coerceAtLeast(0f)
                            if (turning) pages.curler.drag(pulled)
                            if (event.changes.none { it.pressed }) {
                                val speed = finger.calculateVelocity().x.let { if (toLeft) -it else it }
                                val over = turnsPage(pulled, speed / density)
                                if (turning) pages.curler.release(over, speed / size.width) else if (over) pages.endSwipe(toLeft)
                                return@awaitEachGesture
                            }
                        }
                    }
                },
        ) {
            AndroidView(factory = { FragmentContainerView(it).apply { id = R.id.book_pages } }, modifier = Modifier.fillMaxSize())
            pages.curler.curl?.let {
                if (it.slide) PageSlideOverlay(it, Modifier.fillMaxSize()) else PageCurlOverlay(it, colors.paper, Modifier.fillMaxSize())
            }
            DisposableEffect(pages) {
                // The state is not needed later: a restored book is dropped, see dropRestoredBookPages.
                val fragments = activity.supportFragmentManager
                val watch = LostPages {
                    val now = SystemClock.elapsedRealtime()
                    if (lost?.let { now - it < LOST_AGAIN_MS } == true) {
                        Toast.makeText(activity, "This book's pages keep stopping, so it was closed", Toast.LENGTH_LONG).show()
                        close()
                    } else {
                        from = pages.place
                        lost = now
                    }
                }
                fragments.registerFragmentLifecycleCallbacks(watch, true)
                fragments.beginTransaction().add(R.id.book_pages, pages.fragment, PAGES_TAG).commitNowAllowingStateLoss()
                pages.listenForHighlightTaps()
                onDispose {
                    fragments.unregisterFragmentLifecycleCallbacks(watch)
                    if (!fragments.isDestroyed) fragments.beginTransaction().remove(pages.fragment).commitNowAllowingStateLoss()
                }
            }
        }
        if (showLine && inMargin) Box(contentAlignment = Alignment.BottomCenter) { line(Modifier) }
        fun goBack() {
            (returnTo ?: linkFrom)?.let { pages.fragment.go(it) }
            returnTo = null
            linkFrom = null
        }
        linkFrom?.takeIf { !showBars }?.let { BackToPage(it, onReturn = ::goBack, onClose = { linkFrom = null }) }
        // Over the page, so showing them doesn't move the text.
        if (showBars) {
            Bars(
                title = item.title,
                place = place,
                positions = positions,
                chapterOf = ::chapterOf,
                bookmarked = bookmark != null,
                returnTo = returnTo ?: linkFrom,
                onClose = onClose,
                onContents = { showContents = true },
                onBookmark = {
                    if (bookmark != null) library.edit { shelf.deleteMark(bookmark.id) }
                    else scope.launch { mark(place, pages.firstLine() ?: chapterOf(place).orEmpty(), color = null) }
                },
                onSearch = { showSearch = true },
                speaking = speaking,
                onReadAloud = ::readAloud,
                aloud = { if (readingThis) AloudBar(settings) },
                onStyle = { showStyle = true },
                onGo = {
                    returnTo = returnTo ?: place
                    pages.fragment.go(it)
                },
                onReturn = ::goBack,
                left = { at -> pace?.let { leftInBook(chapters, at, it) } },
            )
        }
        picture?.let { PictureScreen(it, onClose = { picture = null }) }
    }
    if (showContents) {
        ContentsSheet(
            contents,
            currentEntry(contents.map { it.file }, fileOf(place.href)),
            marks,
            onPick = {
                returnTo = returnTo ?: place
                pages.fragment.go(it)
                showContents = false
            },
            onPickMark = { mark ->
                returnTo = returnTo ?: place
                placeFrom(mark.place)?.let { pages.fragment.go(it) }
                showContents = false
            },
            onDeleteMark = { library.edit { shelf.deleteMark(it.id) } },
            onDismiss = { showContents = false },
        )
    }
    if (showSearch) {
        BookSearchSheet(
            search,
            chapterOf = ::chapterOf,
            onPick = {
                returnTo = returnTo ?: place
                found = it
                pages.fragment.go(it)
                showSearch = false
            },
            onDismiss = { showSearch = false },
        )
    }
    marks.firstOrNull { it.id == editing }?.let { mark ->
        HighlightDialog(
            mark,
            onSave = {
                library.edit { shelf.updateMark(it) }
                editing = null
            },
            onDelete = {
                library.edit { shelf.deleteMark(mark.id) }
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
    note?.let {
        NoteSheet(
            it,
            onLink = openLink,
            onGo = {
                linkFrom = linkFrom ?: place
                pages.fragment.go(it.link)
                note = null
            },
            onDismiss = { note = null },
        )
    }
    if (showStyle) BookStyleSheet(
        settings,
        onDismiss = { showStyle = false },
        fonts = library.fonts,
        onNewFont = {
            from = pages.place
            remade++
        },
    )
}
