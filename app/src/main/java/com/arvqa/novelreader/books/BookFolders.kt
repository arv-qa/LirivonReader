package com.arvqa.novelreader.books

import android.content.Context

/**
 * The folders the reader added books from, and the files already seen in each. A book the reader
 * removed was seen too, so it doesn't come back. Each mode has its own, and backups have none, as
 * another phone can't use the addresses.
 */
class BookFolders(context: Context) {
    private val prefs = context.getSharedPreferences("book_folders", Context.MODE_PRIVATE)

    /** The addresses of the folders. */
    val all: Set<String> get() = prefs.all.keys

    fun seenIn(folder: String): Set<String> = prefs.getStringSet(folder, null).orEmpty()

    /** Adds [files] to those seen in [folder], which is kept from now on. */
    fun saw(folder: String, files: Collection<String>) = prefs.edit().putStringSet(folder, seenIn(folder) + files).apply()
}
