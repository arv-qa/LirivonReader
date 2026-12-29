package com.arvqa.novelreader.highlights

import android.net.Uri
import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.data.BookMark
import com.arvqa.novelreader.data.Highlight
import com.arvqa.novelreader.data.WebHighlight

/** A highlighted passage: a [web] highlight of a web novel, or a [mark] in a book. */
data class Passage(
    val title: String,
    val chapter: String?,
    val text: String,
    val color: Int,
    val note: String? = null,
    val createdAt: Long,
    val web: Highlight? = null,
    val mark: BookMark? = null,
)

/** The passages of one novel or book, in the order they were given. */
class Highlighted(val title: String, val passages: List<Passage>)

/** The highlights by the novel or book they are in, the one highlighted in last first. */
fun highlighted(web: List<WebHighlight>, marks: List<BookMark>, books: List<Book>): List<Highlighted> {
    val titles = books.associate { it.id to it.title }
    val novels = web.map { (highlight, novel, chapter) ->
        val title = novel ?: Uri.parse(highlight.chapterUrl).host.orEmpty()
        Passage(title, chapter, highlight.text, highlight.color, createdAt = highlight.createdAt, web = highlight)
    }.groupBy { it.title }
    val inBooks = marks.mapNotNull { mark ->
        Passage(titles[mark.bookId].orEmpty(), mark.chapter, mark.text, mark.color ?: return@mapNotNull null, mark.note, mark.createdAt, mark = mark)
    }.groupBy { it.mark!!.bookId }
    return (novels.values + inBooks.values)
        .sortedByDescending { all -> all.maxOf { it.createdAt } }
        .map { Highlighted(it.first().title, it) }
}

/** The highlights as plain text to keep in a file, with each chapter named once above its own. */
fun highlightsText(all: List<Highlighted>): String = buildString {
    for (title in all) {
        appendLine(title.title).appendLine("=".repeat(title.title.length.coerceAtMost(60)))
        var chapter: String? = null
        for (passage in title.passages) {
            appendLine()
            if (passage.chapter != null && passage.chapter != chapter) appendLine("[${passage.chapter}]").appendLine()
            chapter = passage.chapter
            appendLine("“${passage.text.trim()}”")
            passage.note?.let { appendLine("Note: $it") }
        }
        appendLine().appendLine()
    }
}.trimEnd() + "\n"
