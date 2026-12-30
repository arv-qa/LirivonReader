package com.arvqa.novelreader.books

import android.view.View
import android.view.Window
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.IntSize
import com.arvqa.novelreader.settings.PageTurn
import com.arvqa.novelreader.settings.Settings
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import org.readium.r2.shared.publication.Locator

private const val MAX_ZOOM = 5f

/** Which page of [book] shows and how large, and turning it. [onEnd] is called for a turn past its last or first page. */
internal class TurnedPages(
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
            val finger = VelocityTracker()
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.first()
                val moved = change.position - down.position
                finger.addPosition(change.uptimeMillis, change.position)
                val up = event.changes.none { it.pressed }
                val swipe = forward
                if (swipe != null) {
                    // How far it went the way it started; going back counts for nothing.
                    val pulled = ((if (swipe != rightToLeft) -moved.x else moved.x) / size.width).coerceAtLeast(0f)
                    if (lifted) curler.drag(pulled)
                    if (up) {
                        val speed = finger.calculateVelocity().x.let { if (swipe != rightToLeft) -it else it }
                        val over = turnsPage(pulled, speed / density)
                        if (lifted) curler.release(over, speed / size.width)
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
