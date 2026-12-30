package com.arvqa.novelreader.books

import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.extract.ReaderBlock
import com.arvqa.novelreader.reader.AloudTitle
import com.arvqa.novelreader.stats.ReadItem
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.content.Content
import org.readium.r2.shared.publication.services.content.content

/** Android's speech engines refuse longer pieces. */
internal const val MAX_SPOKEN = 3900

/** Enough to listen to for an hour or so, without the wait for a whole book. */
private const val SPOKEN_PAGES = 50

/** A chapter file of a book for read aloud: its text, and where in the book each of its blocks is. */
class Spoken(val chapter: Chapter, val places: List<Locator>)

/** Stands for a chapter file, by its number in the book, where a web chapter has its address. */
fun spokenUrl(bookId: Long, file: Int) = "book:$bookId/$file"

/** The text of the chapter file at [file] in [book], or null when it has none. */
@OptIn(ExperimentalReadiumApi::class)
suspend fun spokenText(book: Publication, bookId: Long, file: Int, title: String?): Spoken? = withContext(Dispatchers.Default) {
    val start = book.readingOrder.getOrNull(file)?.let(book::locatorFromLink) ?: return@withContext null
    val blocks = mutableListOf<ReaderBlock>()
    val places = mutableListOf<Locator>()
    val elements = book.content(start)?.iterator() ?: return@withContext null
    while (elements.hasNext()) {
        val element = elements.next()
        // The content goes on into the next chapter.
        if (!element.locator.href.isEquivalent(start.href)) break
        val text = (element as? Content.TextElement)?.text?.trim().orEmpty()
        if (text.isEmpty()) continue
        pieces(text, MAX_SPOKEN).forEach {
            blocks += ReaderBlock.Paragraph(it)
            places += element.locator
        }
    }
    if (blocks.isEmpty()) return@withContext null
    Spoken(Chapter(spokenUrl(bookId, file), book.metadata.title, title, blocks, prevUrl = null, nextUrl = null), places)
}

/** Up to [SPOKEN_PAGES] pages of [book] from the page [from] on as one chapter, or null when they have no text. */
suspend fun spokenPages(book: PageBook, bookId: Long, from: Int, title: String): Spoken? = withContext(Dispatchers.Default) {
    val blocks = mutableListOf<ReaderBlock>()
    val places = mutableListOf<Locator>()
    for (page in from until minOf(from + SPOKEN_PAGES, book.pageCount)) {
        paragraphs(book.text(page)).flatMap { pieces(it, MAX_SPOKEN) }.forEach {
            blocks += ReaderBlock.Paragraph(it)
            places += pagePlace(page, book.pageCount)
        }
    }
    if (blocks.isEmpty()) return@withContext null
    Spoken(Chapter(spokenUrl(bookId, from), title, "Page ${from + 1}", blocks, prevUrl = null, nextUrl = null), places)
}

/**
 * The book [bookId] for read aloud, which starts with [first]. The file is opened again for each chapter
 * or, in a PDF, the next pages, as the book may be closed by then.
 */
fun bookAloud(library: BookLibrary, bookId: Long, item: ReadItem, first: Spoken, chapters: Boolean): AloudTitle {
    val places = mutableMapOf(first.chapter.url to first.places)
    return AloudTitle(
        item = item,
        chapters = chapters,
        next = { chapter ->
            val next = spokenAfter(library, bookId, chapter)
            // The places of the chapter being read are still needed.
            places.keys.retainAll { it == chapter.url }
            next?.let { places[it.chapter.url] = it.places }
            next?.chapter
        },
        heard = { chapter, paragraph -> places[chapter.url]?.getOrNull(paragraph)?.let { library.savePlace(bookId, it, chapter.chapterTitle) } },
    )
}

/** The next chapter file with text after [chapter], or the next pages with text, or null at the end of the book. */
private suspend fun spokenAfter(library: BookLibrary, bookId: Long, chapter: Chapter): Spoken? {
    val at = chapter.url.substringAfterLast('/').toInt()
    val book = library.dao.get(bookId) ?: error("the book was removed")
    return when (val opened = library.open(book, password = null)) {
        is OpenResult.Opened -> try {
            val contents = contentsOf(opened.book)
            (at + 1 until opened.book.readingOrder.size).firstNotNullOfOrNull { file ->
                spokenText(opened.book, bookId, file, contents.getOrNull(currentEntry(contents.map { it.file }, file))?.title)
            }
        } finally {
            opened.book.close()
        }
        is OpenResult.Pages -> try {
            (at + SPOKEN_PAGES until opened.book.pageCount step SPOKEN_PAGES).firstNotNullOfOrNull { spokenPages(opened.book, bookId, it, book.title) }
        } finally {
            opened.book.close()
        }
        is OpenResult.NeedsPassword -> error("open the book again with its password")
        is OpenResult.Failed -> error(opened.reason)
        is OpenResult.Chapters -> null
    }
}

/** [text] cut at spaces into pieces of at most [max] characters. */
internal fun pieces(text: String, max: Int): List<String> {
    val cut = mutableListOf<String>()
    var rest = text
    while (rest.length > max) {
        val at = rest.lastIndexOf(' ', max).takeIf { it > 0 } ?: max
        cut += rest.take(at)
        rest = rest.drop(at).trimStart()
    }
    return cut + rest
}

/**
 * Which of [texts] to start reading at: the one with the text at the top of the page,
 * [visible], nearest to [progress] through the chapter when several have it.
 */
internal fun startOf(texts: List<String>, visible: String?, progress: Double): Int {
    val near = progress * texts.size
    val top = visible.orEmpty().replace(Regex("\\s+"), " ").trim().take(80)
    val found = if (top.isEmpty()) emptyList() else texts.indices.filter { top in texts[it] || top.startsWith(texts[it]) }
    return found.minByOrNull { abs(it - near) } ?: near.toInt().coerceIn(texts.indices)
}
