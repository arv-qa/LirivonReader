package com.arvqa.novelreader.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import com.arvqa.novelreader.appearance.ColorTheme
import com.arvqa.novelreader.appearance.DateStyle
import com.arvqa.novelreader.appearance.LightOrDark
import com.arvqa.novelreader.appearance.TimeStyle
import com.arvqa.novelreader.books.BookSort
import com.arvqa.novelreader.books.BookStyle
import com.arvqa.novelreader.browser.BrowseMode
import com.arvqa.novelreader.data.siteKey
import com.arvqa.novelreader.novels.ChapterSort
import com.arvqa.novelreader.novels.NovelSort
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

val FONT_SIZES = 14..28 step 2
val LINE_SPACINGS = listOf(1.3f, 1.6f, 1.9f)

/** Reader settings and the mode remembered for each site, kept in SharedPreferences. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private var fontState by mutableStateOf(enumOr(prefs.getString(FONT, null), ReaderFont.Serif))
    var font: ReaderFont
        get() = fontState
        set(value) {
            fontState = value
            prefs.edit().putString(FONT, value.name).apply()
        }

    private var fontSizeState by mutableIntStateOf(prefs.getInt(FONT_SIZE, 18))
    var fontSizeSp: Int
        get() = fontSizeState
        set(value) {
            fontSizeState = value.coerceIn(FONT_SIZES.first, FONT_SIZES.last)
            prefs.edit().putInt(FONT_SIZE, fontSizeState).apply()
        }

    private var lineSpacingState by mutableFloatStateOf(prefs.getFloat(LINE_SPACING, 1.6f))
    var lineSpacing: Float
        get() = lineSpacingState
        set(value) {
            lineSpacingState = value
            prefs.edit().putFloat(LINE_SPACING, value).apply()
        }

    private var themeState by mutableStateOf(readerTheme(prefs.getString(THEME, null)))

    /** The Reader colours picked, or null to follow the phone: Sepia, or Dark in dark mode. */
    var theme: ReaderTheme?
        get() = themeState
        set(value) {
            themeState = value
            prefs.edit().putString(THEME, value?.name).apply()
        }

    private var pageTurningState by mutableStateOf(prefs.getBoolean(PAGE_TURNING, true))

    /** Taps on the left or right third, and the volume keys, turn the page. */
    var pageTurning: Boolean
        get() = pageTurningState
        set(value) {
            pageTurningState = value
            prefs.edit().putBoolean(PAGE_TURNING, value).apply()
        }

    private var autoContinueState by mutableStateOf(prefs.getBoolean(AUTO_CONTINUE, true))

    /** Going on past the end of a chapter opens the next one. */
    var autoContinue: Boolean
        get() = autoContinueState
        set(value) {
            autoContinueState = value
            prefs.edit().putBoolean(AUTO_CONTINUE, value).apply()
        }

    private var keepScreenOnState by mutableStateOf(prefs.getBoolean(KEEP_SCREEN_ON, false))

    /** The screen stays on while Reader Mode is showing. */
    var keepScreenOn: Boolean
        get() = keepScreenOnState
        set(value) {
            keepScreenOnState = value
            prefs.edit().putBoolean(KEEP_SCREEN_ON, value).apply()
        }

    private var pageTurnState by mutableStateOf(enumOr(prefs.getString(PAGE_TURN, null), PageTurn.Slide))
    var pageTurn: PageTurn
        get() = pageTurnState
        set(value) {
            pageTurnState = value
            prefs.edit().putString(PAGE_TURN, value.name).apply()
        }

    private var bookStyleState by mutableStateOf(
        prefs.getString(BOOK_STYLE, null)?.let { runCatching { BookStyle.from(JSONObject(it)) }.getOrNull() } ?: BookStyle(),
    )
    var bookStyle: BookStyle
        get() = bookStyleState
        set(value) {
            bookStyleState = value
            prefs.edit().putString(BOOK_STYLE, value.toJson().toString()).apply()
        }

    private var bookSortState by mutableStateOf(enumOr(prefs.getString(BOOK_SORT, null), BookSort.LastRead))
    var bookSort: BookSort
        get() = bookSortState
        set(value) {
            bookSortState = value
            prefs.edit().putString(BOOK_SORT, value.name).apply()
        }

    private var booksAsListState by mutableStateOf(prefs.getBoolean(BOOKS_AS_LIST, false))

    /** The Books library is a list with details instead of a grid of covers. */
    var booksAsList: Boolean
        get() = booksAsListState
        set(value) {
            booksAsListState = value
            prefs.edit().putBoolean(BOOKS_AS_LIST, value).apply()
        }

    private var bookHistoryEnabledState by mutableStateOf(prefs.getBoolean(BOOK_HISTORY_ENABLED, true))

    /** The books read each day are recorded in the Books history. */
    var bookHistoryEnabled: Boolean
        get() = bookHistoryEnabledState
        set(value) {
            bookHistoryEnabledState = value
            prefs.edit().putBoolean(BOOK_HISTORY_ENABLED, value).apply()
        }

    private var inBooksState by mutableStateOf(prefs.getBoolean(IN_BOOKS, false))

    /** The Books section shows instead of Web Novels. The app opens in the one used last, so this isn't in backups. */
    var inBooks: Boolean
        get() = inBooksState
        set(value) {
            inBooksState = value
            prefs.edit().putBoolean(IN_BOOKS, value).apply()
        }

    private var fullScreenState by mutableStateOf(prefs.getBoolean(FULL_SCREEN, false))

    /** The phone's status and navigation bars are hidden, in every mode. */
    var fullScreen: Boolean
        get() = fullScreenState
        set(value) {
            fullScreenState = value
            prefs.edit().putBoolean(FULL_SCREEN, value).apply()
        }

    private var lightOrDarkState by mutableStateOf(enumOr(prefs.getString(LIGHT_OR_DARK, null), LightOrDark.System))

    /** Whether the screens are light or dark. Incognito mode is dark whatever this says. */
    var lightOrDark: LightOrDark
        get() = lightOrDarkState
        set(value) {
            lightOrDarkState = value
            prefs.edit().putString(LIGHT_OR_DARK, value.name).apply()
        }

    private var lightThemeState by mutableStateOf(enumOr(prefs.getString(LIGHT_THEME, null), ColorTheme.Lavender))

    /** The screens' colours while they are light. */
    var lightTheme: ColorTheme
        get() = lightThemeState
        set(value) {
            lightThemeState = value
            prefs.edit().putString(LIGHT_THEME, value.name).apply()
        }

    private var darkThemeState by mutableStateOf(enumOr(prefs.getString(DARK_THEME, null), ColorTheme.Dusk))

    /** The screens' colours while they are dark. */
    var darkTheme: ColorTheme
        get() = darkThemeState
        set(value) {
            darkThemeState = value
            prefs.edit().putString(DARK_THEME, value.name).apply()
        }

    private var dateStyleState by mutableStateOf(enumOr(prefs.getString(DATE_STYLE, null), DateStyle.Phone))

    /** How the app writes dates. */
    var dateStyle: DateStyle
        get() = dateStyleState
        set(value) {
            dateStyleState = value
            prefs.edit().putString(DATE_STYLE, value.name).apply()
        }

    private var timeStyleState by mutableStateOf(enumOr(prefs.getString(TIME_STYLE, null), TimeStyle.Phone))

    /** How the app writes times. */
    var timeStyle: TimeStyle
        get() = timeStyleState
        set(value) {
            timeStyleState = value
            prefs.edit().putString(TIME_STYLE, value.name).apply()
        }

    private var recordStatsState by mutableStateOf(prefs.getBoolean(RECORD_STATS, true))

    /** Reading time, pages and chapters are recorded for the reading stats. */
    var recordStats: Boolean
        get() = recordStatsState
        set(value) {
            recordStatsState = value
            prefs.edit().putBoolean(RECORD_STATS, value).apply()
        }

    private var minutesGoalState by mutableIntStateOf(prefs.getInt(MINUTES_GOAL, 0))

    /** The minutes to read each day, or 0 for no goal. */
    var minutesGoal: Int
        get() = minutesGoalState
        set(value) {
            minutesGoalState = value
            prefs.edit().putInt(MINUTES_GOAL, value).apply()
        }

    private var booksGoalState by mutableIntStateOf(prefs.getInt(BOOKS_GOAL, 0))

    /** The books to finish each year, or 0 for no goal. */
    var booksGoal: Int
        get() = booksGoalState
        set(value) {
            booksGoalState = value
            prefs.edit().putInt(BOOKS_GOAL, value).apply()
        }

    private var downloadOnWifiOnlyState by mutableStateOf(prefs.getBoolean(DOWNLOAD_ON_WIFI_ONLY, true))

    /** Chapter downloads pause on mobile data and other connections that are charged by use. */
    var downloadOnWifiOnly: Boolean
        get() = downloadOnWifiOnlyState
        set(value) {
            downloadOnWifiOnlyState = value
            prefs.edit().putBoolean(DOWNLOAD_ON_WIFI_ONLY, value).apply()
        }

    private var historyEnabledState by mutableStateOf(prefs.getBoolean(HISTORY_ENABLED, true))

    /** Whether visited pages are recorded in the Web Novels history. */
    var historyEnabled: Boolean
        get() = historyEnabledState
        set(value) {
            historyEnabledState = value
            prefs.edit().putBoolean(HISTORY_ENABLED, value).apply()
        }

    private var novelSortState by mutableStateOf(enumOr(prefs.getString(NOVEL_SORT, null), NovelSort.LastRead))
    var novelSort: NovelSort
        get() = novelSortState
        set(value) {
            novelSortState = value
            prefs.edit().putString(NOVEL_SORT, value.name).apply()
        }

    private var chapterSortState by mutableStateOf(enumOr(prefs.getString(CHAPTER_SORT, null), ChapterSort.First))

    /** How the chapters on every novel's page are sorted. */
    var chapterSort: ChapterSort
        get() = chapterSortState
        set(value) {
            chapterSortState = value
            prefs.edit().putString(CHAPTER_SORT, value.name).apply()
        }

    private var novelsAsGridState by mutableStateOf(prefs.getBoolean(NOVELS_AS_GRID, false))

    /** The Web Novels shelf is a grid of tiles instead of a list. */
    var novelsAsGrid: Boolean
        get() = novelsAsGridState
        set(value) {
            novelsAsGridState = value
            prefs.edit().putBoolean(NOVELS_AS_GRID, value).apply()
        }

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
        .put(THEME, theme?.name)
        .put(PAGE_TURNING, pageTurning)
        .put(AUTO_CONTINUE, autoContinue)
        .put(KEEP_SCREEN_ON, keepScreenOn)
        .put(PAGE_TURN, pageTurn.name)
        .put(BOOK_STYLE, bookStyle.toJson())
        .put(BOOK_SORT, bookSort.name)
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
        theme = readerTheme(json.optString(THEME)) ?: theme
        pageTurning = json.optBoolean(PAGE_TURNING, pageTurning)
        autoContinue = json.optBoolean(AUTO_CONTINUE, autoContinue)
        keepScreenOn = json.optBoolean(KEEP_SCREEN_ON, keepScreenOn)
        pageTurn = enumOr(json.optString(PAGE_TURN), pageTurn)
        json.optJSONObject(BOOK_STYLE)?.let { bookStyle = BookStyle.from(it) }
        bookSort = enumOr(json.optString(BOOK_SORT), bookSort)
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
        const val THEME = "theme"
        const val PAGE_TURNING = "page_turning"
        const val AUTO_CONTINUE = "auto_continue"
        const val KEEP_SCREEN_ON = "keep_screen_on"
        const val PAGE_TURN = "page_turn"
        const val BOOK_STYLE = "book_style"
        const val BOOK_SORT = "book_sort"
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
