package com.arvqa.novelreader.highlights

import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.data.BookMark
import com.arvqa.novelreader.data.Highlight
import com.arvqa.novelreader.data.WebHighlight
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PassagesTest {
    private fun web(url: String, text: String, at: Long, novel: String?, chapter: String?) =
        WebHighlight(Highlight(chapterUrl = url, block = 0, start = 0, end = text.length, text = text, color = 0, createdAt = at), novel, chapter)

    private val novels = listOf(
        web("https://a.example/1", "First words.", at = 5, "Moon Sect", "Chapter 1"),
        web("https://b.example/x", "Unlisted.", at = 1, novel = null, chapter = null),
        web("https://a.example/1", "More words.", at = 2, "Moon Sect", "Chapter 1"),
    )
    private val books = listOf(Book(id = 7, fingerprint = "f", uri = "content://b", title = "A Book", author = null, addedAt = 0))
    private val marks = listOf(
        BookMark(id = 1, bookId = 7, place = "{}", chapter = "One", text = "In a book", color = 2, note = "Why?", createdAt = 9),
        BookMark(id = 2, bookId = 7, place = "{}", chapter = "One", text = "A bookmark", color = null, createdAt = 10),
    )

    @Test
    fun theyAreListedByTitleWithTheLatestFirst() {
        val all = highlighted(novels, marks, books)
        assertEquals(listOf("A Book", "Moon Sect", "b.example"), all.map { it.title })
        assertEquals(listOf("First words.", "More words."), all[1].passages.map { it.text })
        assertEquals(listOf("In a book"), all[0].passages.map { it.text })
    }

    @Test
    fun theFileNamesEachChapterOnce() {
        val expected = """
            A Book
            ======

            [One]

            “In a book”
            Note: Why?


            Moon Sect
            =========

            [Chapter 1]

            “First words.”

            “More words.”
        """.trimIndent() + "\n"
        assertEquals(expected, highlightsText(highlighted(novels.filter { it.novel != null }, marks, books)))
    }
}
