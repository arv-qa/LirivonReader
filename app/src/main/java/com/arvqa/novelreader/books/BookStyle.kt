package com.arvqa.novelreader.books

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.arvqa.novelreader.settings.ReaderTheme
import org.json.JSONObject
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.TextAlign
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.navigator.preferences.Color as PageColor

/** The colours of a book's pages. All but Light are the Reader's. [base] sets Readium's colours for links and pictures. */
enum class BookTheme(val paper: Color, val ink: Color, val base: Theme) {
    Light(Color.White, Color(0xFF1C1B1F), Theme.LIGHT),
    Sepia(ReaderTheme.Sepia.paper, ReaderTheme.Sepia.ink, Theme.SEPIA),
    Dark(ReaderTheme.Dark.paper, ReaderTheme.Dark.ink, Theme.DARK),
    Black(ReaderTheme.Black.paper, ReaderTheme.Black.ink, Theme.DARK),
}

enum class BookFont(val label: String, val family: FontFamily?) {
    Original("Original", null),
    Serif("Serif", FontFamily.SERIF),
    Sans("Sans", FontFamily.SANS_SERIF),
    Mono("Mono", FontFamily.MONOSPACE),
}

enum class BookAlign(val label: String, val align: TextAlign?) {
    Original("Original", null),
    Left("Left", TextAlign.START),
    Justified("Justified", TextAlign.JUSTIFY),
}

val BOOK_TEXT_SIZES = 0.6f..3f
val BOOK_LINE_SPACINGS = 1f..2f
val BOOK_MARGINS = 0f..3f

/**
 * How books look, for all of them. [theme] is null to follow the phone. [textSize] and [margins] are times the usual ones.
 * [ownFont] is the file name of one of the reader's own fonts, to use instead of [font].
 * [ownStyle] keeps the book's own styling, which [lineSpacing], [align] and [hyphens] can't change.
 * [hyphens] is null to split words only in justified text.
 * [scroll] shows a chapter as one long page. [brightness] goes from 0 to 1, or is null
 * for the phone's.
 */
data class BookStyle(
    val theme: BookTheme? = null,
    val textSize: Float = 1f,
    val font: BookFont = BookFont.Original,
    val ownFont: String? = null,
    val margins: Float = 1f,
    val ownStyle: Boolean = true,
    val lineSpacing: Float = 1.5f,
    val align: BookAlign = BookAlign.Original,
    val hyphens: Boolean? = null,
    val scroll: Boolean = false,
    val brightness: Float? = null,
) {
    /** The colours to show, with the phone in [dark] mode or not. */
    fun colors(dark: Boolean) = theme ?: if (dark) BookTheme.Dark else BookTheme.Light

    @OptIn(ExperimentalReadiumApi::class)
    fun preferences(colors: BookTheme) = EpubPreferences(
        theme = colors.base,
        backgroundColor = PageColor(colors.paper.toArgb()),
        textColor = PageColor(colors.ink.toArgb()),
        fontSize = textSize.toDouble(),
        fontFamily = ownFont?.let(::ownFamily) ?: font.family,
        pageMargins = margins.toDouble(),
        publisherStyles = ownStyle,
        lineHeight = if (ownStyle) null else lineSpacing.toDouble(),
        textAlign = if (ownStyle) null else align.align,
        hyphens = if (ownStyle) null else hyphens,
        scroll = scroll,
    )

    fun toJson(): JSONObject = JSONObject()
        .put("page_theme", theme?.name)
        .put("text_size", textSize.toDouble())
        .put("font", font.name)
        .put("own_font", ownFont)
        .put("margins", margins.toDouble())
        .put("own_style", ownStyle)
        .put("line_spacing", lineSpacing.toDouble())
        .put("align", align.name)
        .put("hyphens", hyphens)
        .put("scroll", scroll)
        .put("brightness", brightness?.toDouble())

    companion object {
        /** The style saved as [json], with the usual value for anything it lacks. */
        fun from(json: JSONObject): BookStyle {
            val usual = BookStyle()
            fun theme(name: String) = BookTheme.entries.firstOrNull { it.name == name }
            fun number(name: String, default: Float) = json.optDouble(name, default.toDouble()).toFloat()
            return BookStyle(
                // Up to 8.6.0 it was "theme", which said Light whether or not that was picked.
                theme = theme(json.optString("page_theme")) ?: theme(json.optString("theme")).takeIf { it != BookTheme.Light },
                textSize = number("text_size", usual.textSize).coerceIn(BOOK_TEXT_SIZES),
                font = BookFont.entries.firstOrNull { it.name == json.optString("font") } ?: usual.font,
                ownFont = json.optString("own_font").ifEmpty { null },
                margins = number("margins", usual.margins).coerceIn(BOOK_MARGINS),
                ownStyle = json.optBoolean("own_style", usual.ownStyle),
                lineSpacing = number("line_spacing", usual.lineSpacing).coerceIn(BOOK_LINE_SPACINGS),
                align = BookAlign.entries.firstOrNull { it.name == json.optString("align") } ?: usual.align,
                hyphens = if (json.has("hyphens")) json.optBoolean("hyphens") else null,
                scroll = json.optBoolean("scroll", usual.scroll),
                brightness = if (json.has("brightness")) number("brightness", 0.5f).coerceIn(0f, 1f) else null,
            )
        }
    }
}
