package com.arvqa.novelreader.books

import android.view.Window
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.IntSize
import com.arvqa.novelreader.lookup.LookUp
import com.arvqa.novelreader.settings.PageTurn
import com.arvqa.novelreader.settings.Settings
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jsoup.Jsoup
import org.readium.r2.navigator.DecorableNavigator
import org.readium.r2.navigator.HyperlinkNavigator
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.ReadingProgression
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Layout
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.content.Content
import org.readium.r2.shared.util.AbsoluteUrl

private const val LAYOUT_MS = 400L
internal const val HIGHLIGHTS = "highlights"

/** The Readium page view of [book], and turning its pages. */
@OptIn(ExperimentalReadiumApi::class)
internal class BookPages(
    private val book: Publication,
    start: Locator?,
    private val settings: Settings,
    fonts: List<String>,
    private var colors: BookTheme,
    private val scope: CoroutineScope,
    private val window: Window,
    private val onLink: (String) -> Unit,
    private val onMiddleTap: () -> Unit,
    hideControls: () -> Boolean,
    private val onHighlight: (Locator, color: Int) -> Unit,
    private val onEditHighlight: (id: Long) -> Unit,
    private val onPicture: (Link) -> Unit,
    private val onLookUp: (LookUp, String) -> Unit,
    private val onNote: (Note) -> Unit,
    private val onFollow: (link: Link, left: Locator) -> Unit,
) : EpubNavigatorFragment.Listener, EpubNavigatorFragment.PaginationListener, InputListener {
    val fragment = EpubNavigatorFactory(book).createFragmentFactory(
        initialLocator = start,
        initialPreferences = settings.bookStyle.preferences(colors),
        listener = this,
        paginationListener = this,
        // The screen already keeps the page clear of the camera cutout.
        configuration = EpubNavigatorFragment.Configuration {
            shouldApplyInsetsPadding = false
            fonts.forEach { font -> addFontFamilyDeclaration(ownFamily(font)) { addFontFace { addSource(addressOf(font)) } } }
            selectionActionModeCallback = SelectionMenu(window.context, onHighlight = ::highlight, onCopy = ::copy, onLookUp = ::lookUp)
        },
    ).instantiate(EpubNavigatorFragment::class.java.classLoader!!, EpubNavigatorFragment::class.java.name) as EpubNavigatorFragment

    val curler = PageCurler(scope, window, view = { fragment.publicationView }, go = { forward -> go(forward, animated = false) }, hideControls = hideControls)

    /** Whether the page shown is its chapter's first or last. A page of a fixed-layout book is always both. */
    private var firstInChapter = true
    private var lastInChapter = book.metadata.layout == Layout.FIXED

    /** How many pages the chapter has at the current text size. */
    var pageCount by mutableIntStateOf(1)
        private set

    private var shown = settings.bookStyle
    private var size = IntSize.Zero

    /** The place to go back to once the page has a new layout, which would otherwise show other text. */
    private var kept by mutableStateOf<Locator?>(null)
    private var returning: Job? = null

    /** Whether the page is being laid out again, so the place it reports isn't the reader's. */
    val isMoving get() = kept != null

    /** Where the reader is, also while the page is being laid out again. */
    val place get() = kept ?: fragment.currentLocator.value

    init {
        fragment.addInputListener(this)
    }

    /** Reports taps on highlights. Readium can only take this once the fragment is in the activity. */
    fun listenForHighlightTaps() {
        fragment.addDecorationListener(
            HIGHLIGHTS,
            object : DecorableNavigator.Listener {
                override fun onDecorationActivated(event: DecorableNavigator.OnActivatedEvent): Boolean {
                    onEditHighlight(event.decoration.id.toLong())
                    return true
                }
            },
        )
    }

    private fun highlight(color: Int) = withSelection { onHighlight(it, color) }

    private fun copy() = withSelection { copyText(window.context, it.text.highlight.orEmpty()) }

    private fun lookUp(kind: LookUp) = withSelection { onLookUp(kind, it.text.highlight.orEmpty()) }

    private fun withSelection(use: (Locator) -> Unit) {
        scope.launch {
            fragment.currentSelection()?.let { use(it.locator) }
            fragment.clearSelection()
        }
    }

    /** The start of the text on the page shown. */
    suspend fun firstLine(): String? = visibleText()?.replace(Regex("\\s+"), " ")?.trim()?.take(120)?.ifEmpty { null }

    /** The text of the first paragraph on the page shown. */
    suspend fun visibleText(): String? = fragment.firstVisibleElementLocator()?.text?.highlight

    /** Shows the book in [style] and [colors], at the same place. */
    fun show(style: BookStyle, colors: BookTheme) {
        // The brightness is the window's, so a change to it leaves the page alone.
        val changed = style.copy(brightness = null) != shown.copy(brightness = null) || colors != this.colors
        shown = style
        this.colors = colors
        if (!changed) return
        keepPlace()
        fragment.submitPreferences(style.preferences(colors))
    }

    /** The page has a new [size], as after turning the phone. */
    fun resized(size: IntSize) {
        if (this.size != IntSize.Zero && this.size != size) keepPlace()
        this.size = size
    }

    private fun keepPlace() {
        val place = place
        kept = place
        returning?.cancel()
        returning = scope.launch {
            // Readium doesn't say when the new layout is done.
            delay(LAYOUT_MS)
            fragment.go(place)
            delay(LAYOUT_MS)
            kept = null
        }
    }

    private val rightToLeft get() = fragment.overflow.value.readingProgression == ReadingProgression.RTL

    private fun go(forward: Boolean, animated: Boolean) {
        if (forward) fragment.goForward(animated) else fragment.goBackward(animated)
    }

    /** False on the book's last page, or its first when not [forward]. */
    private fun canGo(forward: Boolean): Boolean {
        val lastWay = if (forward) book.readingOrder.last() else book.readingOrder.first()
        val inLastChapter = fragment.currentLocator.value.href.removeFragment().isEquivalent(lastWay.url())
        return !(inLastChapter && if (forward) lastInChapter else firstInChapter)
    }

    /** Whether the page shown is the book's last. */
    suspend fun isAtEnd(): Boolean {
        if (canGo(forward = true)) return false
        if (!settings.bookStyle.scroll || book.metadata.layout == Layout.FIXED) return true
        return fragment.evaluateJavascript("(function(){var e=document.scrollingElement;return e.scrollTop+window.innerHeight>=e.scrollHeight-8})()") == "true"
    }

    /** Turns the page as a tap or a volume key does. */
    fun turn(forward: Boolean) {
        if (settings.bookStyle.scroll) {
            scrollOn(forward)
        } else if (settings.pageTurn != PageTurn.Curl) {
            go(forward, animated = settings.pageTurn == PageTurn.Slide)
        } else if (canGo(forward) && curler.start(forward, toLeft = forward != rightToLeft)) {
            curler.release(over = true)
        }
    }

    /** Scrolls by most of a screen, or on to the next or previous chapter at the end of this one. */
    private fun scrollOn(forward: Boolean) {
        scope.launch {
            val moved = fragment.evaluateJavascript(
                "(function(){var e=document.scrollingElement,b=e.scrollTop;" +
                    "e.scrollTop=b${if (forward) "+" else "-"}window.innerHeight*0.9;return Math.abs(e.scrollTop-b)>1})()",
            )
            if (moved != "true") go(forward, animated = false)
        }
    }

    /** Lifts the page for a swipe [toLeft]. False when it doesn't follow the finger; then [endSwipe] turns it. */
    fun startSwipe(toLeft: Boolean): Boolean {
        val forward = toLeft != rightToLeft
        return settings.pageTurn != PageTurn.None && canGo(forward) && curler.start(forward, toLeft, slide = settings.pageTurn == PageTurn.Slide)
    }

    fun endSwipe(toLeft: Boolean) {
        if (settings.pageTurn == PageTurn.None) go(forward = toLeft != rightToLeft, animated = false)
    }

    override fun onTap(event: TapEvent): Boolean {
        val width = fragment.publicationView.width
        val picture = pictureAt(event)
        when {
            !settings.pageTurning -> if (picture != null) onPicture(picture) else onMiddleTap()
            event.point.x < width / 3f -> turn(forward = rightToLeft)
            event.point.x > width * 2 / 3f -> turn(forward = !rightToLeft)
            picture != null -> onPicture(picture)
            else -> onMiddleTap()
        }
        return true
    }

    /** The picture tapped, unless it fills most of the page, as a cover does, where a tap shows the controls. */
    private fun pictureAt(event: TapEvent): Link? {
        val target = event.targetElement ?: return null
        val page = fragment.publicationView
        if (target.rect.width() * target.rect.height() > 0.6f * page.width * page.height) return null
        return (target.content as? Content.ImageElement)?.embeddedLink
    }

    override fun onPageChanged(pageIndex: Int, totalPages: Int, locator: Locator) {
        pageCount = totalPages
        val leftmost = pageIndex <= 0
        val rightmost = pageIndex >= totalPages - 1
        firstInChapter = if (rightToLeft) rightmost else leftmost
        lastInChapter = if (rightToLeft) leftmost else rightmost
    }

    /** Shows a footnote over the page. Any other link in the book goes to its page. */
    override fun shouldFollowInternalLink(link: Link, context: HyperlinkNavigator.LinkContext?): Boolean {
        val text = (context as? HyperlinkNavigator.FootnoteContext)?.noteContent
        // One without words, as a picture, can only be seen on its page.
        if (text == null || Jsoup.parse(text).text().isBlank()) {
            onFollow(link, place)
            return true
        }
        onNote(Note(text, link))
        return false
    }

    override fun onExternalLinkActivated(url: AbsoluteUrl) {
        if (url.isHttp) onLink(url.toString())
    }
}
