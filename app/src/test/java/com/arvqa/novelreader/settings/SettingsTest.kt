package com.arvqa.novelreader.settings

import android.app.Application
import android.content.Context
import com.arvqa.novelreader.appearance.ColorTheme
import com.arvqa.novelreader.appearance.DateStyle
import com.arvqa.novelreader.appearance.LightOrDark
import com.arvqa.novelreader.appearance.TimeStyle
import com.arvqa.novelreader.books.BookGroup
import com.arvqa.novelreader.books.BookSort
import com.arvqa.novelreader.books.BookStyle
import com.arvqa.novelreader.browser.BrowseMode
import com.arvqa.novelreader.novels.ChapterSort
import com.arvqa.novelreader.novels.NovelSort
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What the reader set must outlive an update, so the names and types it is stored under stay the same. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SettingsTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val style = BookStyle(brightness = 0.5f)

    /** Every setting, away from its default, as it is stored. */
    private val stored = mapOf(
        "font_family" to "Mono",
        "font_size_sp" to 24,
        "line_spacing" to 1.9f,
        "reader_margins" to 1.5f,
        "reader_justify" to true,
        "reader_brightness" to 0.25f,
        "theme" to "Black",
        "page_turning" to false,
        "auto_continue" to false,
        "keep_screen_on" to true,
        "aloud_speed" to 1.5f,
        "aloud_voice" to "en-in-x-ena-local",
        "aloud_continue" to false,
        "page_turn" to "Curl",
        "book_style" to style.toJson().toString(),
        "book_progress" to false,
        "book_sort" to BookSort.entries.last().name,
        "book_group" to BookGroup.entries.last().name,
        "books_as_list" to true,
        "book_history_enabled" to false,
        "in_books" to true,
        "full_screen" to true,
        "light_or_dark" to "Dark",
        "light_theme" to "Mint",
        "dark_theme" to "Forest",
        "date_style" to DateStyle.entries.last().name,
        "time_style" to TimeStyle.entries.last().name,
        "record_stats" to false,
        "minutes_goal" to 30,
        "books_goal" to 12,
        "download_on_wifi_only" to false,
        "history_enabled" to false,
        "novel_sort" to NovelSort.entries.last().name,
        "chapter_sort" to ChapterSort.entries.last().name,
        "novels_as_grid" to true,
        "site_modes" to "a.example=Clean",
        "site_reader_selectors" to "a.example=#text",
    )

    private fun setAll(settings: Settings) = with(settings) {
        font = ReaderFont.Mono
        fontSizeSp = 24
        lineSpacing = 1.9f
        margins = 1.5f
        justify = true
        brightness = 0.25f
        theme = ReaderTheme.Black
        pageTurning = false
        autoContinue = false
        keepScreenOn = true
        aloudSpeed = 1.5f
        aloudVoice = "en-in-x-ena-local"
        aloudContinue = false
        pageTurn = PageTurn.Curl
        bookStyle = style
        bookProgress = false
        bookSort = BookSort.entries.last()
        bookGroup = BookGroup.entries.last()
        booksAsList = true
        bookHistoryEnabled = false
        inBooks = true
        fullScreen = true
        lightOrDark = LightOrDark.Dark
        lightTheme = ColorTheme.Mint
        darkTheme = ColorTheme.Forest
        dateStyle = DateStyle.entries.last()
        timeStyle = TimeStyle.entries.last()
        recordStats = false
        minutesGoal = 30
        booksGoal = 12
        downloadOnWifiOnly = false
        historyEnabled = false
        novelSort = NovelSort.entries.last()
        chapterSort = ChapterSort.entries.last()
        novelsAsGrid = true
        rememberMode("https://a.example/1", BrowseMode.Clean)
        setReaderSelector("https://a.example/1", "#text")
    }

    /** The settings as they are read, by the names of a backup. */
    private fun Settings.read() = toJson().let { json -> json.keys().asSequence().associateWith { json.get(it).toString() } }

    @Test
    fun eachSettingIsStoredUnderItsName() {
        setAll(Settings(context))
        assertEquals(stored, prefs.all)
    }

    @Test
    fun storedSettingsAreReadAgain() {
        val settings = Settings(context)
        val usual = settings.read()
        setAll(settings)
        val again = Settings(context)
        assertEquals(settings.read(), again.read())
        assertEquals(true, again.inBooks)
        // So that none is missed above.
        assertEquals(emptyList<String>(), usual.keys.filter { usual[it] == again.read()[it] })
    }

    @Test
    fun aNewInstallHasTheUsualSettings() {
        val settings = Settings(context)
        assertEquals(ReaderFont.Serif, settings.font)
        assertEquals(18, settings.fontSizeSp)
        assertEquals(1.6f, settings.lineSpacing)
        assertEquals(1f, settings.margins)
        assertNull(settings.brightness)
        assertNull(settings.theme)
        assertEquals(1f, settings.aloudSpeed)
        assertNull(settings.aloudVoice)
        assertEquals(PageTurn.Slide, settings.pageTurn)
        assertEquals(BookStyle(), settings.bookStyle)
        assertEquals(LightOrDark.System, settings.lightOrDark)
        assertEquals(ColorTheme.Lavender, settings.lightTheme)
        assertEquals(ColorTheme.Dusk, settings.darkTheme)
        assertEquals(BookSort.LastRead, settings.bookSort)
        assertEquals(BookGroup.None, settings.bookGroup)
        assertEquals(NovelSort.LastRead, settings.novelSort)
        assertEquals(ChapterSort.First, settings.chapterSort)
        assertEquals(DateStyle.Phone, settings.dateStyle)
        assertEquals(TimeStyle.Phone, settings.timeStyle)
        assertEquals(listOf(0, 0), listOf(settings.minutesGoal, settings.booksGoal))
        val on = with(settings) { listOf(pageTurning, bookProgress, autoContinue, aloudContinue, bookHistoryEnabled, recordStats, downloadOnWifiOnly, historyEnabled) }
        val off = with(settings) { listOf(justify, keepScreenOn, booksAsList, inBooks, fullScreen, novelsAsGrid, browsingRemoved) }
        assertEquals(listOf(true), on.distinct())
        assertEquals(listOf(false), off.distinct())
    }

    @Test
    fun aBackupLeavesOutTheReadersFont() {
        val settings = Settings(context)
        settings.bookStyle = BookStyle(ownFont = "A.ttf")
        val backup = settings.toJson()
        settings.restore(JSONObject(backup.toString()))
        assertEquals("A.ttf", settings.bookStyle.ownFont)
        settings.bookStyle = BookStyle()
        settings.restore(JSONObject(backup.toString()))
        assertNull(settings.bookStyle.ownFont)
    }

    @Test
    fun aBackupBringsThemBackAndAnEmptyOneChangesNothing() {
        val settings = Settings(context)
        setAll(settings)
        val saved = settings.read()
        settings.restore(JSONObject())
        assertEquals(saved, settings.read())

        val backup = settings.toJson().toString()
        prefs.edit().clear().commit()
        val fresh = Settings(context).apply { restore(JSONObject(backup)) }
        assertEquals(saved, fresh.read())
        assertEquals(stored - "in_books", prefs.all)
    }

    @Test
    fun badValuesAreLeftOut() {
        prefs.edit().putString("font_family", "Comic").putString("theme", "Pink").putString("book_style", "{").commit()
        val settings = Settings(context)
        assertEquals(ReaderFont.Serif, settings.font)
        assertNull(settings.theme)
        assertEquals(BookStyle(), settings.bookStyle)
        settings.fontSizeSp = 99
        assertEquals(40, prefs.getInt("font_size_sp", 0))
        settings.theme = ReaderTheme.Dark
        settings.theme = null
        assertEquals(false, prefs.contains("theme"))
    }
}
