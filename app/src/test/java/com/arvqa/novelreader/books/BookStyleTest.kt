package com.arvqa.novelreader.books

import android.app.Application
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** On a simulated Android, for its JSON. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BookStyleTest {
    @Test
    fun theBooksOwnStylingLeavesItsSpacingAndAlignmentAlone() {
        val style = BookStyle(lineSpacing = 1.8f, align = BookAlign.Justified, textSize = 2f)
        assertNull(style.preferences(BookTheme.Light).lineHeight)
        assertNull(style.preferences(BookTheme.Light).textAlign)
        assertEquals(2.0, style.preferences(BookTheme.Light).fontSize!!, 0.001)
        assertEquals(1.8, style.copy(ownStyle = false).preferences(BookTheme.Light).lineHeight!!, 0.001)
        assertNull(style.copy(hyphens = true).preferences(BookTheme.Light).hyphens)
        assertNull(style.copy(ownStyle = false).preferences(BookTheme.Light).hyphens)
        assertEquals(false, style.copy(ownStyle = false, hyphens = false).preferences(BookTheme.Light).hyphens)
    }

    @Test
    fun keepsTheReadersFontAndHyphens() {
        val style = BookStyle(font = BookFont.Sans, ownFont = "Literata.ttf", hyphens = false)
        assertEquals(style, BookStyle.from(style.toJson()))
        assertEquals(BookStyle(), BookStyle.from(BookStyle().toJson()))
        assertEquals("Own Literata.ttf", style.preferences(BookTheme.Light).fontFamily?.name)
        assertEquals(BookFont.Sans.family, style.copy(ownFont = null).preferences(BookTheme.Light).fontFamily)
    }

    @Test
    fun followsThePhoneUntilAThemeIsPicked() {
        assertEquals(BookTheme.Light, BookStyle().colors(dark = false))
        assertEquals(BookTheme.Dark, BookStyle().colors(dark = true))
        BookTheme.entries.forEach { assertEquals(it, BookStyle(theme = it).colors(dark = true)) }
    }

    @Test
    fun keepsThePickedTheme() {
        (BookTheme.entries + null).forEach { assertEquals(it, BookStyle.from(BookStyle(theme = it).toJson()).theme) }
        // Up to 8.6.0 Light was saved with any other change, so it may not have been picked.
        assertNull(BookStyle.from(JSONObject().put("theme", "Light")).theme)
        assertEquals(BookTheme.Sepia, BookStyle.from(JSONObject().put("theme", "Sepia")).theme)
    }

    @Test
    fun marksTheChapterBeingRead() {
        // A cover, two chapters with the second in three parts, and a file with no entry of its own after it.
        val files = listOf(0, 1, 2, 2, 2, 5)
        assertEquals(1, currentEntry(files, 1))
        assertEquals(2, currentEntry(files, 2))
        assertEquals(2, currentEntry(files, 4))
        assertEquals(5, currentEntry(files, 9))
        assertEquals(-1, currentEntry(listOf(3, -1), 1))
        assertEquals(-1, currentEntry(emptyList(), 0))
    }
}
