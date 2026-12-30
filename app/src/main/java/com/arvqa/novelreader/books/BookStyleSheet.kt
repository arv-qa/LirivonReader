package com.arvqa.novelreader.books

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.library.Options
import com.arvqa.novelreader.reader.Choices
import com.arvqa.novelreader.reader.Toggle
import com.arvqa.novelreader.settings.PageTurn
import com.arvqa.novelreader.settings.Settings
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * The Aa sheet of a book: its text, colours, brightness and page turning. A book of pictures
 * has no [hasText] to change, and [hasTheme] only when it isn't a comic. A comic has a
 * [direction] instead, which [onDirection] changes for that comic alone. [fonts] are the
 * reader's own, and [onNewFont] is called once one is added and picked.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookStyleSheet(
    settings: Settings,
    onDismiss: () -> Unit,
    hasText: Boolean = true,
    hasTheme: Boolean = true,
    direction: ComicDirection? = null,
    onDirection: (ComicDirection) -> Unit = {},
    fonts: BookFonts? = null,
    onNewFont: () -> Unit = {},
) {
    val style = settings.bookStyle
    fun change(to: BookStyle) {
        settings.bookStyle = to
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (direction != null) Options("Reading direction", ComicDirection.entries, direction, onDirection) { it.label }
            if (hasText) {
                Level("Text size", "${percent(style.textSize)}%", style.textSize, BOOK_TEXT_SIZES, step = 0.1f) { change(style.copy(textSize = it)) }
                Level("Margins", "${percent(style.margins)}%", style.margins, BOOK_MARGINS, step = 0.25f) { change(style.copy(margins = it)) }
            }
            if (hasTheme) Options("Theme", listOf(null) + BookTheme.entries, style.theme, { change(style.copy(theme = it)) }) { it?.name ?: "Auto" }
            if (hasText) {
                Fonts(style, fonts, ::change, onNewFont)
                Toggle("Keep the book's own styling", style.ownStyle) { change(style.copy(ownStyle = it)) }
                if (!style.ownStyle) {
                    Level("Line spacing", "${percent(style.lineSpacing)}%", style.lineSpacing, BOOK_LINE_SPACINGS, step = 0.1f) { change(style.copy(lineSpacing = it)) }
                    Choices("Alignment", BookAlign.entries, style.align, { change(style.copy(align = it)) }) { it.label }
                    Toggle("Hyphenate words at the end of a line", style.hyphens ?: (style.align == BookAlign.Justified)) { change(style.copy(hyphens = it)) }
                }
            }
            Toggle("Use the phone's brightness", style.brightness == null) { change(style.copy(brightness = if (it) null else 0.5f)) }
            style.brightness?.let { Level("Brightness", "${percent(it)}%", it, 0f..1f) { level -> change(style.copy(brightness = level)) } }
            if (hasText) Toggle("Scroll instead of turning pages", style.scroll) { change(style.copy(scroll = it)) }
            val scrolls = if (hasText) style.scroll else direction == ComicDirection.Webtoon
            if (!scrolls) Choices("Page turn", PageTurn.entries, settings.pageTurn, { settings.pageTurn = it }) { it.name }
            Toggle("Tap the sides or press a volume key to turn the page", settings.pageTurning) { settings.pageTurning = it }
            if (direction == null) Toggle("Show progress at the bottom of the page", settings.bookProgress) { settings.bookProgress = it }
            Toggle("Keep the screen on while reading", settings.keepScreenOn) { settings.keepScreenOn = it }
        }
    }
}

/** The fonts to pick from: those every book has, and the reader's own [fonts], which can be added and removed here. */
@Composable
private fun Fonts(style: BookStyle, fonts: BookFonts?, change: (BookStyle) -> Unit, onNewFont: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val name = fonts?.add(uri)
            if (name == null) {
                Toast.makeText(context, "That isn't a font that can be used here. Choose a TTF or OTF file.", Toast.LENGTH_LONG).show()
            } else {
                change(style.copy(ownFont = name))
                onNewFont()
            }
        }
    }
    val own = style.ownFont?.takeIf { it in fonts?.names.orEmpty() }
    // The usual ones by their entry, and the reader's own by their file's name.
    Options<Any>(
        "Font", BookFont.entries + fonts?.names.orEmpty(), own ?: style.font,
        { change(if (it is BookFont) style.copy(font = it, ownFont = null) else style.copy(ownFont = it as String)) },
    ) { if (it is BookFont) it.label else (it as String).substringBeforeLast('.') }
    Row {
        // Many file apps don't know the type of a font file.
        TextButton(onClick = { files.launch(arrayOf("font/*", "application/*")) }) { Text("Add a font file") }
        if (own != null) {
            TextButton(onClick = {
                change(style.copy(ownFont = null))
                fonts?.remove(own)
            }) { Text("Remove this font") }
        }
    }
}

internal fun percent(level: Float) = (level * 100).roundToInt()

/** A slider named [title], moving in steps of [step], or freely when that is 0. */
@Composable
internal fun Level(title: String, shown: String, value: Float, range: ClosedFloatingPointRange<Float>, step: Float = 0f, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.weight(1f))
        Text(shown, style = MaterialTheme.typography.bodySmall)
    }
    val steps = if (step == 0f) 0 else ((range.endInclusive - range.start) / step).roundToInt() - 1
    // The slider also reports a value that didn't change, which would lay the page out again.
    Slider(value = value, onValueChange = { if (it != value) onChange(it) }, valueRange = range, steps = steps)
}
