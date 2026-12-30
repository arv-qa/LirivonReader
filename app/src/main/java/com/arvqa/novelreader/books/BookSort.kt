package com.arvqa.novelreader.books

import com.arvqa.novelreader.data.Book

/** The orders the library can list books in. */
enum class BookSort(val label: String) {
    LastRead("Last read"),
    Title("Title"),
    Author("Author"),
    DateAdded("Date added"),
}

/** What the library can put together under a heading. */
enum class BookGroup(val label: String) {
    None("Nothing"),
    Series("Series"),
    Author("Author"),
}

/**
 * [books], which are sorted, under the headings that [by] gives them, in the order of the alphabet.
 * Those without a series or author come last. A series goes by its numbers. With no headings there is one group, named null.
 */
internal fun grouped(books: List<Book>, by: BookGroup): List<Pair<String?, List<Book>>> {
    val (nameOf, without) = when (by) {
        BookGroup.None -> return listOf(null to books)
        BookGroup.Series -> Pair({ book: Book -> book.series }, "Not in a series")
        BookGroup.Author -> Pair({ book: Book -> book.author }, "No author")
    }
    val groups = books.groupBy { nameOf(it).orEmpty().trim().lowercase() }.toSortedMap(compareBy<String> { it.isEmpty() }.thenBy { it })
    return groups.map { (key, inside) ->
        val inOrder = if (by == BookGroup.Series && key.isNotEmpty()) inside.sortedWith(compareBy(nullsLast()) { it.seriesNumber }) else inside
        (if (key.isEmpty()) without else nameOf(inside.first())!!.trim()) to inOrder
    }
}

/** The series of [book] and its number there, as in "Dune 2", or null when it isn't in one. */
internal fun seriesText(book: Book): String? = book.series?.ifEmpty { null }?.let { listOfNotNull(it, book.seriesNumber?.let(::numberText)).joinToString(" ") }

/** [number] as it is written in a series: 2 or 2.5. */
internal fun numberText(number: Double): String = number.toString().removeSuffix(".0")

/** The one of [books] opened last, to go on with, or null when none was. */
internal fun lastRead(books: List<Book>): Book? = books.filter { it.lastReadAt != null }.maxByOrNull { it.lastReadAt!! }

/** [books] in the order of [sort]. Never opened books come after the ones being read, newest first. */
internal fun sorted(books: List<Book>, sort: BookSort): List<Book> = when (sort) {
    BookSort.LastRead -> books.sortedWith(compareByDescending<Book> { it.lastReadAt ?: 0L }.thenByDescending { it.addedAt })
    BookSort.Title -> books.sortedBy { it.title.lowercase() }
    BookSort.Author -> books.sortedWith(compareBy<Book, String?>(nullsLast()) { it.author?.lowercase() }.thenBy { it.title.lowercase() })
    BookSort.DateAdded -> books.sortedByDescending { it.addedAt }
}
