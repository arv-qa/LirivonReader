package com.arvqa.novelreader.books

import com.arvqa.novelreader.data.Book

/** The orders the library can list books in. */
enum class BookSort(val label: String) {
    LastRead("Last read"),
    Title("Title"),
    Author("Author"),
    DateAdded("Date added"),
}

/** The one of [books] opened last, to go on with, or null when none was. */
internal fun lastRead(books: List<Book>): Book? = books.filter { it.lastReadAt != null }.maxByOrNull { it.lastReadAt!! }

/** [books] in the order of [sort]. Never opened books come after the ones being read, newest first. */
internal fun sorted(books: List<Book>, sort: BookSort): List<Book> = when (sort) {
    BookSort.LastRead -> books.sortedWith(compareByDescending<Book> { it.lastReadAt ?: 0L }.thenByDescending { it.addedAt })
    BookSort.Title -> books.sortedBy { it.title.lowercase() }
    BookSort.Author -> books.sortedWith(compareBy<Book, String?>(nullsLast()) { it.author?.lowercase() }.thenBy { it.title.lowercase() })
    BookSort.DateAdded -> books.sortedByDescending { it.addedAt }
}
