package com.arvqa.novelreader.library

/** The words of a search. Split once per search, not once per entry, as History can hold thousands. */
internal fun searchWords(query: String): List<String> = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

/** Whether each of [words] is in any of [fields], ignoring case. No words match all. */
internal fun matches(words: List<String>, vararg fields: String?): Boolean =
    words.all { word -> fields.any { it?.contains(word, ignoreCase = true) == true } }
