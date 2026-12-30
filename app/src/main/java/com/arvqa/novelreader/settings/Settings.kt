package com.arvqa.novelreader.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import com.arvqa.novelreader.appearance.ColorTheme
import com.arvqa.novelreader.appearance.DateStyle
import com.arvqa.novelreader.appearance.LightOrDark
import com.arvqa.novelreader.appearance.TimeStyle
import com.arvqa.novelreader.books.BookGroup
import com.arvqa.novelreader.books.BookSort
import com.arvqa.novelreader.books.BookStyle
import com.arvqa.novelreader.browser.BrowseMode
import com.arvqa.novelreader.data.siteKey
import com.arvqa.novelreader.novels.ChapterSort
import com.arvqa.novelreader.novels.NovelSort
import kotlin.reflect.KProperty
import org.json.JSONObject

enum class ReaderFont(val label: String, val family: FontFamily) {
    Serif("Serif", FontFamily.Serif),
    Sans("Sans serif", FontFamily.SansSerif),
    Mono("Monospace", FontFamily.Monospace),
}

/** Reader colours. Sepia is the mockup's. */
enum class ReaderTheme(val label: String, val paper: Color, val ink: Color, val muted: Color, val accent: Color) {
    Sepia("Sepia", Color(0xFFF7EEDF), Color(0xFF3B2F25), Color(0xFFE9DCC6), Color(0xFF5E7B57)),
    Dark("Dark", Color(0xFF1F1F1F), Color(0xFFD8D4CC), Color(0xFF3A3A3A), Color(0xFF5E7B57)),
    Black("Black", Color(0xFF000000), Color(0xFFB8B4AC), Color(0xFF262626), Color(0xFF4A6345)),
}

/** How a book's pages turn. */
enum class PageTurn { Slide, Curl, None }

val FONT_SIZES = 14..40 step 2
val LINE_SPACINGS = listOf(1.3f, 1.6f, 1.9f)

/** How wide Reader Mode's margins can be, as a part of the usual ones. */
val MARGINS_RANGE = 0f..3f

/** Reader settings and the mode remembered for each site, kept in SharedPreferences. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** A setting that the screens follow. Setting it also stores it, as [put] says. */
    private inner class Stored<T>(value: T, private val put: SharedPreferences.Editor.(T) -> Unit) {
        private var current by mutableStateOf(value)

        operator fun getValue(settings: Settings, property: KProperty<*>): T = current

        operator fun setValue(settings: Settings, property: KProperty<*>, value: T) {
            current = value
            prefs.edit().apply { put(value) }.apply()
        }
    }

    private fun flag(key: String, default: Boolean) = Stored(prefs.getBoolean(key, default)) { putBoolean(key, it) }

    private fun number(key: String, default: Int) = Stored(prefs.getInt(key, default)) { putInt(key, it) }

    private inline fun <reified T : Enum<T>> choice(key: String, default: T) = Stored(enumOr(prefs.getString(key, null), default)) { putString(key, it.name) }

    var font by choice(FONT, ReaderFont.Serif)

    private var fontSizeState by number(FONT_SIZE, 18)
    var fontSizeSp: Int
        get() = fontSizeState
        set(value) {
            fontSizeState = value.coerceIn(FONT_SIZES.first, FONT_SIZES.last)
        }

    var lineSpacing by Stored(prefs.getFloat(LINE_SPACING, 1.6f)) { putFloat(LINE_SPACING, it) }

    /** The space beside Reader Mode's text, as a part of the usual one. */
    var margins by Stored(prefs.getFloat(MARGINS, 1f)) { putFloat(MARGINS, it) }

    /** Reader Mode's text ends evenly on the right too. */
    var justify by flag(JUSTIFY, false)

    /** How bright the screen is in Reader Mode, from 0 to 1, or null for the phone's own brightness. */
    var brightness: Float? by Stored(if (prefs.contains(BRIGHTNESS)) prefs.getFloat(BRIGHTNESS, 0f) else null) {
        if (it == null) remove(BRIGHTNESS) else putFloat(BRIGHTNESS, it)
    }

    /** The Reader colours picked, or null to follow the phone: Sepia, or Dark in dark mode. */
    var theme: ReaderTheme? by Stored(readerTheme(prefs.getString(THEME, null))) { putString(THEME, it?.name) }

    /** Taps on the left or right third, and the volume keys, turn the page. */
    var pageTurning by flag(PAGE_TURNING, true)

    /** Going on past the end of a chapter opens the next one. */
    var autoContinue by flag(AUTO_CONTINUE, true)

    /** The screen stays on while Reader Mode is showing. */
    var keepScreenOn by flag(KEEP_SCREEN_ON, false)

    /** How fast read aloud speaks, as a part of the phone's own speech rate. */
    var aloudSpeed by Stored(prefs.getFloat(ALOUD_SPEED, 1f)) { putFloat(ALOUD_SPEED, it) }

    /** The voice read aloud speaks with, by the speech engine's name for it, or null for the phone's own. */
    var aloudVoice: String? by Stored(prefs.getString(ALOUD_VOICE, null)) { putString(ALOUD_VOICE, it) }

    /** Read aloud goes on to the next chapter. */
    var aloudContinue by flag(ALOUD_CONTINUE, true)

    var pageTurn by choice(PAGE_TURN, PageTurn.Slide)

    var bookStyle by Stored(
        prefs.getString(BOOK_STYLE, null)?.let { runCatching { BookStyle.from(JSONObject(it)) }.getOrNull() } ?: BookStyle(),
    ) { putString(BOOK_STYLE, it.toJson().toString()) }

    /** A line under a book's page says how far the reader is. */
    var bookProgress by flag(BOOK_PROGRESS, true)

    var bookSort by choice(BOOK_SORT, BookSort.LastRead)

    /** What the Books library puts together under a heading. */
    var bookGroup by choice(BOOK_GROUP, BookGroup.None)

    /** The Books library is a list with details instead of a grid of covers. */
    var booksAsList by flag(BOOKS_AS_LIST, false)

    /** The books read each day are recorded in the Books history. */
    var bookHistoryEnabled by flag(BOOK_HISTORY_ENABLED, true)

    /** The Books section shows instead of Web Novels. The app opens in the one used last, so this isn't in backups. */
    var inBooks by flag(IN_BOOKS, false)

    /** The phone's status and navigation bars are hidden, in every mode. */
    var fullScreen by flag(FULL_SCREEN, false)

    /** Whether the screens are light or dark. Incognito mode is dark whatever this says. */
    var lightOrDark by choice(LIGHT_OR_DARK, LightOrDark.System)

    /** The screens' colours while they are light. */
    var lightTheme by choice(LIGHT_THEME, ColorTheme.Lavender)

    /** The screens' colours while they are dark. */
    var darkTheme by choice(DARK_THEME, ColorTheme.Dusk)

    /** How the app writes dates. */
    var dateStyle by choice(DATE_STYLE, DateStyle.Phone)

    /** How the app writes times. */
    var timeStyle by choice(TIME_STYLE, TimeStyle.Phone)

    /** Reading time, pages and chapters are recorded for the reading stats. */
    var recordStats by flag(RECORD_STATS, true)

    /** The minutes to read each day, or 0 for no goal. */
    var minutesGoal by number(MINUTES_GOAL, 0)

    /** The books to finish each year, or 0 for no goal. */
    var booksGoal by number(BOOKS_GOAL, 0)

    /** Chapter downloads pause on mobile data and other connections that are charged by use. */
    var downloadOnWifiOnly by flag(DOWNLOAD_ON_WIFI_ONLY, true)

    /** Whether visited pages are recorded in the Web Novels history. */
    var historyEnabled by flag(HISTORY_ENABLED, true)

    var novelSort by choice(NOVEL_SORT, NovelSort.LastRead)

    /** How the chapters on every novel's page are sorted. */
    var chapterSort by choice(CHAPTER_SORT, ChapterSort.First)

    /** The Web Novels shelf is a grid of tiles instead of a list. */
    var novelsAsGrid by flag(NOVELS_AS_GRID, false)

    /** What the web browser of version 6 and earlier kept has been deleted. */
    var browsingRemoved: Boolean
        get() = prefs.getBoolean(BROWSING_REMOVED, false)
        set(value) = prefs.edit().putBoolean(BROWSING_REMOVED, value).remove("search_engine").apply()

    private var siteModes = parseSiteModes(prefs.getString(SITE_MODES, "").orEmpty())

    /**
     * The web mode last chosen for [url]'s site; Normal Web when none was. Reader is never
     * remembered, so it opens only when asked: a Reader saved by version 2.1.0 reads as Normal Web.
     */
    fun modeFor(url: String): BrowseMode =
        siteKey(url)?.let { siteModes[it] }?.takeIf { it != BrowseMode.Reader } ?: BrowseMode.Normal

    fun rememberMode(url: String, mode: BrowseMode) {
        if (mode == BrowseMode.Reader) return
        val key = siteKey(url) ?: return
        siteModes = if (mode == BrowseMode.Normal) siteModes - key else siteModes + (key to mode)
        prefs.edit().putString(SITE_MODES, formatSiteModes(siteModes)).apply()
    }

    private var siteSelectors by mutableStateOf(parseSiteSelectors(prefs.getString(SITE_SELECTORS, "").orEmpty()))

    /** Where Reader Mode finds the chapter text on [url]'s site, as the reader picked it, or null. */
    fun readerSelectorFor(url: String): String? = siteKey(url)?.let { siteSelectors[it] }

    /** Saves the [selector] picked for [url]'s site; null forgets it. */
    fun setReaderSelector(url: String, selector: String?) {
        val key = siteKey(url) ?: return
        siteSelectors = if (selector == null) siteSelectors - key else siteSelectors + (key to selector)
        prefs.edit().putString(SITE_SELECTORS, formatSiteSelectors(siteSelectors)).apply()
    }

    /** The settings, for a backup. */
    fun toJson(): JSONObject = JSONObject()
        .put(FONT, font.name)
        .put(FONT_SIZE, fontSizeSp)
        .put(LINE_SPACING, lineSpacing.toDouble())
        .put(MARGINS, margins.toDouble())
        .put(JUSTIFY, justify)
        .put(BRIGHTNESS, brightness?.toDouble())
        .put(THEME, theme?.name)
        .put(PAGE_TURNING, pageTurning)
        .put(AUTO_CONTINUE, autoContinue)
        .put(KEEP_SCREEN_ON, keepScreenOn)
        .put(ALOUD_SPEED, aloudSpeed.toDouble())
        .put(ALOUD_VOICE, aloudVoice)
        .put(ALOUD_CONTINUE, aloudContinue)
        .put(PAGE_TURN, pageTurn.name)
        // The reader's own fonts aren't in the backup.
        .put(BOOK_STYLE, bookStyle.copy(ownFont = null).toJson())
        .put(BOOK_PROGRESS, bookProgress)
        .put(BOOK_SORT, bookSort.name)
        .put(BOOK_GROUP, bookGroup.name)
        .put(BOOKS_AS_LIST, booksAsList)
        .put(BOOK_HISTORY_ENABLED, bookHistoryEnabled)
        .put(FULL_SCREEN, fullScreen)
        .put(LIGHT_OR_DARK, lightOrDark.name)
        .put(LIGHT_THEME, lightTheme.name)
        .put(DARK_THEME, darkTheme.name)
        .put(DATE_STYLE, dateStyle.name)
        .put(TIME_STYLE, timeStyle.name)
        .put(DOWNLOAD_ON_WIFI_ONLY, downloadOnWifiOnly)
        .put(RECORD_STATS, recordStats)
        .put(MINUTES_GOAL, minutesGoal)
        .put(BOOKS_GOAL, booksGoal)
        .put(HISTORY_ENABLED, historyEnabled)
        .put(NOVEL_SORT, novelSort.name)
        .put(CHAPTER_SORT, chapterSort.name)
        .put(NOVELS_AS_GRID, novelsAsGrid)
        .put(SITE_MODES, formatSiteModes(siteModes))
        .put(SITE_SELECTORS, formatSiteSelectors(siteSelectors))

    /** Takes the settings from a backup, keeping the current value of any it lacks; site modes and Reader picks are added. */
    fun restore(json: JSONObject) {
        font = enumOr(json.optString(FONT), font)
        fontSizeSp = json.optInt(FONT_SIZE, fontSizeSp)
        lineSpacing = json.optDouble(LINE_SPACING, lineSpacing.toDouble()).toFloat()
        margins = json.optDouble(MARGINS, margins.toDouble()).toFloat().coerceIn(MARGINS_RANGE)
        justify = json.optBoolean(JUSTIFY, justify)
        if (json.has(BRIGHTNESS)) brightness = json.optDouble(BRIGHTNESS, 0.5).toFloat().coerceIn(0f, 1f)
        theme = readerTheme(json.optString(THEME)) ?: theme
        pageTurning = json.optBoolean(PAGE_TURNING, pageTurning)
        autoContinue = json.optBoolean(AUTO_CONTINUE, autoContinue)
        keepScreenOn = json.optBoolean(KEEP_SCREEN_ON, keepScreenOn)
        aloudSpeed = json.optDouble(ALOUD_SPEED, aloudSpeed.toDouble()).toFloat()
        aloudVoice = json.optString(ALOUD_VOICE).ifEmpty { aloudVoice }
        aloudContinue = json.optBoolean(ALOUD_CONTINUE, aloudContinue)
        pageTurn = enumOr(json.optString(PAGE_TURN), pageTurn)
        json.optJSONObject(BOOK_STYLE)?.let { bookStyle = BookStyle.from(it).copy(ownFont = bookStyle.ownFont) }
        bookProgress = json.optBoolean(BOOK_PROGRESS, bookProgress)
        bookSort = enumOr(json.optString(BOOK_SORT), bookSort)
        bookGroup = enumOr(json.optString(BOOK_GROUP), bookGroup)
        booksAsList = json.optBoolean(BOOKS_AS_LIST, booksAsList)
        bookHistoryEnabled = json.optBoolean(BOOK_HISTORY_ENABLED, bookHistoryEnabled)
        fullScreen = json.optBoolean(FULL_SCREEN, fullScreen)
        lightOrDark = enumOr(json.optString(LIGHT_OR_DARK), lightOrDark)
        lightTheme = enumOr(json.optString(LIGHT_THEME), lightTheme)
        darkTheme = enumOr(json.optString(DARK_THEME), darkTheme)
        dateStyle = enumOr(json.optString(DATE_STYLE), dateStyle)
        timeStyle = enumOr(json.optString(TIME_STYLE), timeStyle)
        downloadOnWifiOnly = json.optBoolean(DOWNLOAD_ON_WIFI_ONLY, downloadOnWifiOnly)
        recordStats = json.optBoolean(RECORD_STATS, recordStats)
        minutesGoal = json.optInt(MINUTES_GOAL, minutesGoal)
        booksGoal = json.optInt(BOOKS_GOAL, booksGoal)
        historyEnabled = json.optBoolean(HISTORY_ENABLED, historyEnabled)
        novelSort = enumOr(json.optString(NOVEL_SORT), novelSort)
        chapterSort = enumOr(json.optString(CHAPTER_SORT), chapterSort)
        novelsAsGrid = json.optBoolean(NOVELS_AS_GRID, novelsAsGrid)
        siteModes = siteModes + parseSiteModes(json.optString(SITE_MODES))
        prefs.edit().putString(SITE_MODES, formatSiteModes(siteModes)).apply()
        siteSelectors = siteSelectors + parseSiteSelectors(json.optString(SITE_SELECTORS))
        prefs.edit().putString(SITE_SELECTORS, formatSiteSelectors(siteSelectors)).apply()
    }

    private companion object {
        const val FONT = "font_family"
        const val FONT_SIZE = "font_size_sp"
        const val LINE_SPACING = "line_spacing"
        const val MARGINS = "reader_margins"
        const val JUSTIFY = "reader_justify"
        const val BRIGHTNESS = "reader_brightness"
        const val THEME = "theme"
        const val PAGE_TURNING = "page_turning"
        const val AUTO_CONTINUE = "auto_continue"
        const val KEEP_SCREEN_ON = "keep_screen_on"
        const val ALOUD_SPEED = "aloud_speed"
        const val ALOUD_VOICE = "aloud_voice"
        const val ALOUD_CONTINUE = "aloud_continue"
        const val PAGE_TURN = "page_turn"
        const val BOOK_STYLE = "book_style"
        const val BOOK_PROGRESS = "book_progress"
        const val BOOK_SORT = "book_sort"
        const val BOOK_GROUP = "book_group"
        const val BOOKS_AS_LIST = "books_as_list"
        const val BOOK_HISTORY_ENABLED = "book_history_enabled"
        const val IN_BOOKS = "in_books"
        const val FULL_SCREEN = "full_screen"
        const val LIGHT_OR_DARK = "light_or_dark"
        const val LIGHT_THEME = "light_theme"
        const val DARK_THEME = "dark_theme"
        const val DATE_STYLE = "date_style"
        const val TIME_STYLE = "time_style"
        const val RECORD_STATS = "record_stats"
        const val MINUTES_GOAL = "minutes_goal"
        const val BOOKS_GOAL = "books_goal"
        const val DOWNLOAD_ON_WIFI_ONLY = "download_on_wifi_only"
        const val SITE_MODES = "site_modes"
        const val SITE_SELECTORS = "site_reader_selectors"
        const val HISTORY_ENABLED = "history_enabled"
        const val NOVEL_SORT = "novel_sort"
        const val CHAPTER_SORT = "chapter_sort"
        const val NOVELS_AS_GRID = "novels_as_grid"
        const val BROWSING_REMOVED = "browsing_removed"
    }
}

private fun readerTheme(name: String?) = ReaderTheme.entries.firstOrNull { it.name == name }

private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: default

/** Reads "site=Mode" lines, skipping any it does not understand. */
internal fun parseSiteModes(text: String): Map<String, BrowseMode> =
    text.lines().mapNotNull { line ->
        val site = line.substringBefore('=', "")
        val mode = BrowseMode.entries.firstOrNull { it.name == line.substringAfter('=') }
        if (site.isEmpty() || mode == null) null else site to mode
    }.toMap()

internal fun formatSiteModes(modes: Map<String, BrowseMode>): String =
    modes.entries.joinToString("\n") { "${it.key}=${it.value.name}" }

/** Reads "site=selector" lines, skipping any it does not understand. A selector may hold "=". */
internal fun parseSiteSelectors(text: String): Map<String, String> =
    text.lines().mapNotNull { line ->
        val site = line.substringBefore('=', "")
        val selector = line.substringAfter('=', "")
        if (site.isEmpty() || selector.isEmpty()) null else site to selector
    }.toMap()

internal fun formatSiteSelectors(selectors: Map<String, String>): String =
    selectors.entries.joinToString("\n") { "${it.key}=${it.value}" }
