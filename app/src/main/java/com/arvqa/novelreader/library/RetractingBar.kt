package com.arvqa.novelreader.library

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** How far a finger moves up the page before the bar goes, or down before it is back. */
private val DRAG = 24.dp

/**
 * A [page] under a [bar] that is out of sight while [away]. [onAway] is called when a finger scrolls the page: with true
 * on the way down the page, and false on the way back up. The finger is watched and not the scrolling, as the page
 * also scrolls when it opens at the reader's place, and when its height changes with the bar.
 * With [held] the bar stays and fingers don't change it, and with [over] it comes over the page, which stays where it is.
 */
@Composable
internal fun RetractingBar(away: Boolean, onAway: (Boolean) -> Unit, modifier: Modifier = Modifier, held: Boolean = false, over: Boolean = false, bar: @Composable () -> Unit, page: @Composable () -> Unit) {
    val watching by rememberUpdatedState(!held && !over)
    val change by rememberUpdatedState(onAway)
    val barAway by animateFloatAsState(if (away && !held && !over) 1f else 0f, label = "bar")
    val pageAway by animateFloatAsState(if (away && !held) 1f else 0f, label = "page")
    Layout(
        contents = listOf({ Box { page() } }, { Box { bar() } }),
        modifier = modifier.clipToBounds().pointerInput(Unit) {
            awaitEachGesture {
                var from = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position.y
                while (true) {
                    // Two fingers zoom.
                    val finger = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull()?.takeIf { it.pressed } ?: break
                    val moved = finger.position.y - from
                    if (moved in -DRAG.toPx()..DRAG.toPx()) continue
                    from = finger.position.y
                    if (watching) change(moved < 0)
                }
            }
        },
    ) { (pages, bars), constraints ->
        val top = bars.first().measure(constraints.copy(minHeight = 0))
        // The page changes height once, before the bar goes or after it is back, as a web page is slow to lay itself out again.
        val height = if (pageAway > 0f) constraints.maxHeight else (constraints.maxHeight - top.height).coerceAtLeast(0)
        val under = pages.first().measure(constraints.copy(minHeight = height, maxHeight = height))
        layout(constraints.maxWidth, constraints.maxHeight) {
            under.place(0, (top.height * (1 - pageAway)).roundToInt())
            if (barAway < 1f) top.place(0, -(top.height * barAway).roundToInt())
        }
    }
}
