package com.arvqa.novelreader.books

import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.settings.Settings
import kotlin.math.roundToInt
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.services.positions

/**
 * The controls over the page: the book's [title] and the menus at the top, and the slider
 * through the whole book at the bottom. [positions] split the book evenly, whatever the text
 * size, and are empty until counted. After a jump, [returnTo] is the place it left. A book of
 * pictures has no [onSearch] or [onReadAloud], and [contents] names what its first button shows.
 * The slider of a comic goes the way its [direction] does: for a webtoon, down the side.
 * [left] says how long the rest takes from a page, once that is known. [aloud] shows under the buttons.
 */
@Composable
internal fun Bars(
    title: String,
    place: Locator,
    positions: List<Locator>,
    chapterOf: (Locator) -> String?,
    bookmarked: Boolean,
    returnTo: Locator?,
    onClose: () -> Unit,
    onContents: () -> Unit,
    onBookmark: () -> Unit,
    onSearch: (() -> Unit)?,
    speaking: Boolean,
    onReadAloud: (() -> Unit)?,
    onStyle: () -> Unit,
    onGo: (Locator) -> Unit,
    onReturn: () -> Unit,
    aloud: @Composable () -> Unit,
    contents: String = "Contents",
    direction: ComicDirection? = null,
    left: (at: Int) -> String? = { null },
) {
    // Where the finger is on the slider, until it lets go.
    var dragged by remember { mutableStateOf<Int?>(null) }
    val at = dragged ?: ((place.locations.position ?: 1) - 1).coerceIn(0, (positions.size - 1).coerceAtLeast(0))
    @Composable
    fun PlaceSlider(modifier: Modifier = Modifier) {
        val layout = when (direction) {
            null -> LocalLayoutDirection.current
            ComicDirection.RightToLeft -> LayoutDirection.Rtl
            else -> LayoutDirection.Ltr
        }
        CompositionLocalProvider(LocalLayoutDirection provides layout) {
            Slider(
                value = at.toFloat(),
                onValueChange = { dragged = it.roundToInt() },
                onValueChangeFinished = {
                    dragged?.let { onGo(positions[it]) }
                    dragged = null
                },
                valueRange = 0f..(positions.size - 1).toFloat(),
                modifier = modifier,
            )
        }
    }
    Column {
        Surface(tonalElevation = 3.dp, shadowElevation = 3.dp) {
            Column(Modifier.fillMaxWidth().padding(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Close the book")
                    }
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onContents) { Text(contents) }
                    Spacer(Modifier.weight(1f))
                    if (onSearch != null) IconButton(onClick = onSearch) {
                        Icon(painterResource(R.drawable.ic_search), contentDescription = "Search in this book")
                    }
                    if (onReadAloud != null) IconButton(onClick = onReadAloud) {
                        Icon(
                            painterResource(if (speaking) R.drawable.ic_pause else R.drawable.ic_play_arrow),
                            contentDescription = if (speaking) "Pause reading aloud" else "Read aloud",
                        )
                    }
                    IconButton(onClick = onBookmark) {
                        Icon(
                            painterResource(if (bookmarked) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border),
                            contentDescription = if (bookmarked) "Remove bookmark" else "Bookmark this page",
                        )
                    }
                    TextButton(onClick = onStyle) { Text("Aa") }
                }
                aloud()
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(8.dp), contentAlignment = Alignment.CenterEnd) {
            if (direction == ComicDirection.Webtoon && positions.size > 1) {
                Surface(shape = CircleShape, tonalElevation = 3.dp, shadowElevation = 3.dp) { PlaceSlider(Modifier.padding(horizontal = 4.dp, vertical = 12.dp).downwards()) }
            }
        }
        if (positions.size < 2) return@Column
        Surface(tonalElevation = 3.dp, shadowElevation = 3.dp) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(chapterOf(positions[at]).orEmpty(), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${at * 100 / (positions.size - 1)}% · ${at + 1} of ${positions.size}", style = MaterialTheme.typography.bodySmall)
                        left(at)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                    if (returnTo != null) TextButton(onClick = onReturn) { Text("Back to ${returnTo.locations.position ?: "where you were"}") }
                }
                if (direction != ComicDirection.Webtoon) PlaceSlider()
            }
        }
    }
}

/** Turns what goes from left to right to go from the top down. */
private fun Modifier.downwards() = layout { measurable, room ->
    val placeable = measurable.measure(Constraints(room.minHeight, room.maxHeight, room.minWidth, room.maxWidth))
    val aside = (placeable.width - placeable.height) / 2
    layout(placeable.height, placeable.width) { placeable.place(-aside, aside) }
}.graphicsLayer { rotationZ = 90f }

/** Keeps the screen on while a book is open, if [settings] says so. */
@Composable
internal fun KeepScreenOn(settings: Settings) {
    val view = LocalView.current
    DisposableEffect(settings.keepScreenOn) {
        view.keepScreenOn = settings.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
}

/** Calls [turn] when a volume key is pressed, if [settings] says so. [pages] are what it turns. */
@Composable
internal fun VolumeKeys(pages: Any, settings: Settings, turn: (forward: Boolean) -> Unit) {
    val view = LocalView.current
    DisposableEffect(pages) {
        // Asked before the phone changes the volume, whatever has the focus.
        val keys = View.OnUnhandledKeyEventListener { _, event ->
            val forward = when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> true
                KeyEvent.KEYCODE_VOLUME_UP -> false
                else -> return@OnUnhandledKeyEventListener false
            }
            if (!settings.pageTurning) return@OnUnhandledKeyEventListener false
            // Take the key up too, so the volume does not change.
            if (event.action == KeyEvent.ACTION_DOWN) turn(forward)
            true
        }
        view.addOnUnhandledKeyEventListener(keys)
        onDispose { view.removeOnUnhandledKeyEventListener(keys) }
    }
}

/** Lights [window] at [level] while a book is open, or as the phone does when null. */
@Composable
internal fun Brightness(window: Window, level: Float?) {
    fun light(brightness: Float) {
        window.attributes = window.attributes.apply { screenBrightness = brightness }
    }
    DisposableEffect(level) {
        // At 0 some phones turn the screen off.
        light(level?.coerceAtLeast(0.01f) ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
        onDispose { light(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) }
    }
}
