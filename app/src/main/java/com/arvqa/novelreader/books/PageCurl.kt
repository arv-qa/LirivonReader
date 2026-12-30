package com.arvqa.novelreader.books

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.Window
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Turns the pages of [view] with a curl or a slide: a picture of the current page is laid over it,
 * [go] moves the book underneath, and the picture curls or slides away. Going back moves it the other way.
 * [hideControls] takes away what lies over the page, and says whether there was anything.
 */
class PageCurler(
    private val scope: CoroutineScope,
    private val window: Window,
    private val view: () -> View,
    private val go: (forward: Boolean) -> Unit,
    private val hideControls: () -> Boolean,
) {
    /** The page going away over the book, or null when no page is turning. It slides flat when [slide]. */
    class Curl(val page: ImageBitmap, val toLeft: Boolean, val slide: Boolean) {
        val progress = Animatable(0f).apply { updateBounds(0f, 1f) }
    }

    var curl by mutableStateOf<Curl?>(null)
        private set

    /** A turn from its first touch on: how far the finger pulled the page, how it let go, and whether the next turn waits for it. */
    private class Turn {
        var finger by mutableFloatStateOf(0f)
        val released = CompletableDeferred<LetGo>()
        val hurried = CompletableDeferred<Unit>()
        lateinit var job: Job
    }

    /** The page goes over when [over], otherwise it falls back. It moves on at [speed], in pages a second. */
    private class LetGo(val over: Boolean, val speed: Float)

    private var last: Turn? = null

    /**
     * Starts a turn that follows [drag] until [release]. A turn that is still going over is
     * finished at once. False while a finger holds a page.
     */
    fun start(forward: Boolean, toLeft: Boolean, slide: Boolean = false): Boolean {
        val before = last?.takeIf { it.job.isActive }
        if (before?.released?.isCompleted == false) return false
        before?.hurried?.complete(Unit)
        val turn = Turn()
        last = turn
        turn.job = scope.launch {
            before?.job?.join()
            try {
                turn(turn, forward, toLeft, slide, afterAnother = before != null)
            } finally {
                curl = null
            }
        }
        return true
    }

    /** How far the finger has pulled the page, from 0 to 1. */
    fun drag(progress: Float) {
        last?.finger = progress.coerceIn(0f, 1f)
    }

    /** Lets go of the page at [speed], in pages a second: it goes over when [over], otherwise it falls back. */
    fun release(over: Boolean, speed: Float = 0f) {
        last?.released?.complete(LetGo(over, speed))
    }

    private suspend fun turn(turn: Turn, forward: Boolean, toLeft: Boolean, slide: Boolean, afterAnother: Boolean) {
        // Gone from the screen after two frames, so not in the picture. So is the page of the turn before.
        if (hideControls() || afterAnother) repeat(2) { withFrameNanos {} }
        val picture = copyOf(view(), window)
        if (picture == null) {
            // No picture, no curl, but the page still turns.
            if (turn.released.await().over) go(forward)
            return
        }
        val curl = Curl(picture.asImageBitmap(), toLeft, slide)
        this.curl = curl
        val letGo = coroutineScope {
            val following = launch { snapshotFlow { turn.finger }.collect { curl.progress.snapTo(it) } }
            // The picture has to be on screen before the page under it changes.
            repeat(2) { withFrameNanos {} }
            go(forward)
            turn.released.await().also { following.cancel() }
        }
        coroutineScope {
            // A finger that was turning back as it let go doesn't pull the page that way first.
            val speed = if (letGo.over) letGo.speed.coerceAtLeast(0f) else letGo.speed.coerceAtMost(0f)
            val moving = launch { curl.progress.animateTo(if (letGo.over) 1f else 0f, spring(stiffness = TURN_STIFFNESS), speed) }
            val hurrying = launch {
                turn.hurried.await()
                // The next turn takes a picture of the page under this one, which has to be drawn by then.
                delay(DRAWN_MS)
                moving.cancel()
            }
            moving.join()
            hurrying.cancel()
        }
        if (!letGo.over) {
            go(!forward)
            // The page that comes back needs a moment to be drawn under the picture.
            delay(RETURN_MS)
        }
    }
}

/** The page goes on at the speed of the finger and slows down, over about 300 ms. */
private const val TURN_STIFFNESS = 400f
private const val DRAWN_MS = 50L
private const val RETURN_MS = 200L

/** How much of the screen a swipe has to cross to turn the page. */
private const val TURN_AFTER = 1 / 3f

/** How much of it a quick swipe has to cross, and how many dp a second that is, as elsewhere in Android. */
private const val FLICK_AFTER = 0.15f
private const val FLICK_SPEED = 400

/** Whether a swipe that [pulled] the page this far, from 0 to 1, turns it when let go at [speed], in dp a second. */
internal fun turnsPage(pulled: Float, speed: Float): Boolean = pulled > TURN_AFTER || pulled > FLICK_AFTER && speed > FLICK_SPEED

/** What [window] shows in [view]'s place, or null when it can't be copied. */
private suspend fun copyOf(view: View, window: Window): Bitmap? {
    if (view.width == 0 || view.height == 0) return null
    val corner = IntArray(2).also(view::getLocationInWindow)
    val area = Rect(corner[0], corner[1], corner[0] + view.width, corner[1] + view.height)
    val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    return suspendCancellableCoroutine { waiting ->
        try {
            PixelCopy.request(window, area, picture, { result -> waiting.resume(picture.takeIf { result == PixelCopy.SUCCESS }) }, Handler(Looper.getMainLooper()))
        } catch (e: IllegalArgumentException) {
            waiting.resume(null) // The window has nothing drawn yet.
        }
    }
}

/**
 * The line a page curling to the left folds along at [progress], as its x at the top and
 * at the bottom of a page [width] by [height]. It crosses the page from right to left,
 * leaning most half way, so the bottom corner lifts first.
 */
internal fun foldAt(progress: Float, width: Float, height: Float): Pair<Float, Float> {
    val x = width * (1 - progress)
    val lean = height * 0.2f * sin(PI.toFloat() * progress)
    return x + lean to x - lean
}

/** The corners of the part of the page that is right of the fold from [top] to [bottom]. */
internal fun liftedCorners(top: Offset, bottom: Offset, width: Float, height: Float): List<Offset> {
    // Early in a turn only the bottom corner is up, and the fold starts part way down the right edge.
    if (top.x <= width) return listOf(top, Offset(width, 0f), Offset(width, height), bottom)
    val start = height * (top.x - width) / (top.x - bottom.x)
    return listOf(Offset(width, start), Offset(width, height), bottom)
}

/** Where [point] lands when the page is folded over along the line from [top] to [bottom]. */
internal fun foldOver(point: Offset, top: Offset, bottom: Offset): Offset {
    val along = (bottom - top) / hypot(bottom.x - top.x, bottom.y - top.y)
    val from = point - top
    val on = along * (from.x * along.x + from.y * along.y)
    return top + on * 2f - from
}

/** Draws [curl]: the part of the page still flat, and the part folded over it, showing the back of the [paper]. */
@Composable
fun PageCurlOverlay(curl: PageCurler.Curl, paper: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val (topX, bottomX) = foldAt(curl.progress.value, size.width, size.height)
        val top = Offset(topX, 0f)
        val bottom = Offset(bottomX, size.height)
        // The page left of the fold. The fold's ends can lie outside the page.
        val flat = Path().apply {
            moveTo(-size.width, 0f)
            lineTo(top.x, top.y)
            lineTo(bottom.x, bottom.y)
            lineTo(-size.width, size.height)
            close()
        }
        // The page right of the fold, laid over to the left.
        val folded = Path().apply {
            liftedCorners(top, bottom, size.width, size.height).map { foldOver(it, top, bottom) }.forEachIndexed { i, at -> if (i == 0) moveTo(at.x, at.y) else lineTo(at.x, at.y) }
            close()
        }
        // One pixel square to the fold, towards the flat page.
        val across = Offset(top.y - bottom.y, bottom.x - top.x) / hypot(bottom.x - top.x, bottom.y - top.y)
        val shadow = 28f * density
        // A page curling to the right is the same drawing in a mirror, with its picture turned back.
        scale(if (curl.toLeft) 1f else -1f, 1f) {
            val page: DrawScope.() -> Unit = {
                scale(if (curl.toLeft) 1f else -1f, 1f) { drawImage(curl.page) }
            }
            clipPath(flat) { page() }
            // The lifted page's shadow on the page underneath.
            val under = Path().apply {
                moveTo(top.x, top.y)
                lineTo(top.x + shadow, top.y)
                lineTo(bottom.x + shadow, bottom.y)
                lineTo(bottom.x, bottom.y)
                close()
            }
            drawPath(under, Brush.linearGradient(listOf(Color(0x55000000), Color.Transparent), top, top - across * shadow))
            clipPath(folded) {
                withTransform({ transform(foldMatrix(top, bottom)) }) { page() }
                // The back of the paper: the print shows through faintly, and it darkens towards the fold.
                drawPath(folded, paper.copy(alpha = 0.85f))
                drawPath(folded, Brush.linearGradient(listOf(Color(0x44000000), Color.Transparent), top, top + across * shadow * 2f))
            }
        }
    }
}

/** Draws [curl] sliding off flat, with its shadow on the page underneath. */
@Composable
fun PageSlideOverlay(curl: PageCurler.Curl, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val gone = size.width * curl.progress.value
        val shadow = 12f * density
        scale(if (curl.toLeft) 1f else -1f, 1f) {
            translate(left = -gone) {
                drawRect(
                    Brush.horizontalGradient(listOf(Color(0x33000000), Color.Transparent), startX = size.width, endX = size.width + shadow),
                    topLeft = Offset(size.width, 0f),
                    size = Size(shadow, size.height),
                )
                scale(if (curl.toLeft) 1f else -1f, 1f) { drawImage(curl.page) }
            }
        }
    }
}

/** [foldOver] as a transformation of the whole page. */
private fun foldMatrix(top: Offset, bottom: Offset): Matrix {
    val origin = foldOver(Offset.Zero, top, bottom)
    val x = foldOver(Offset(1f, 0f), top, bottom) - origin
    val y = foldOver(Offset(0f, 1f), top, bottom) - origin
    return Matrix().apply {
        this[0, 0] = x.x
        this[0, 1] = x.y
        this[1, 0] = y.x
        this[1, 1] = y.y
        this[3, 0] = origin.x
        this[3, 1] = origin.y
    }
}
