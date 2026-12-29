package com.arvqa.novelreader.data

/*
 * WebNovel (webnovel.com) has two addresses for each page, with and without names: /book/lantern_22/low-tide_60
 * and /book/22/60. On its phone site the novel's own page also shows the chapters, below the reviews.
 */

private val ADDRESS = Regex("https?://((?:www\\.|m\\.)?webnovel\\.com)/book/(?:[^/?#]*_)?(\\d+)(?:/(?:[^/?#]*_)?(\\d+))?/?(?:[?#].*)?", RegexOption.IGNORE_CASE)
private val TITLE = Regex("(.+?) Chapter (\\d+) - (.*) - WebNovel", RegexOption.IGNORE_CASE)
private val FIRST_CHAPTER = Regex("\"urlTemplate\"\\s*:\\s*\"[^\"]*/book/[^\"/]+/(\\d+)\"")

/** The address without names of WebNovel's page of a novel or chapter at [url], or null for any other page. */
internal fun webNovelAddress(url: String): String? =
    ADDRESS.matchEntire(url)?.let { "https://${it.groupValues[1].lowercase()}/book/${it.groupValues[2]}" + if (it.groupValues[3].isEmpty()) "" else "/${it.groupValues[3]}" }

/** The number in WebNovel's address of the novel's own page at [url], or null for any other page. */
internal fun webNovelBook(url: String): String? = ADDRESS.matchEntire(url)?.takeIf { it.groupValues[3].isEmpty() }?.groupValues?.get(2)

/** The number in the address of the chapter at [url] on WebNovel, or null for any other page. */
internal fun webNovelChapter(url: String): String? = ADDRESS.matchEntire(url)?.groupValues?.get(3)?.ifEmpty { null }

/** The address of the first chapter of the novel whose own page on WebNovel is at [url], from its [html], or null for any other page. */
internal fun webNovelStart(html: String, url: String): String? {
    val book = webNovelBook(url) ?: return null
    val number = FIRST_CHAPTER.find(html) ?: Regex("/book/(?:[^/\"]*_)?$book/(?:[^/\"]*_)?(\\d+)\"").find(html) ?: return null
    return "${webNovelAddress(url)}/${number.groupValues[1]}"
}

/** The novel's name and the chapter's in the [title] of a chapter's page on WebNovel, or null for any other title. */
internal fun webNovelNames(title: String): Pair<String, String>? =
    TITLE.matchEntire(title.trim())?.let { it.groupValues[1] to "Chapter ${it.groupValues[2]}: ${it.groupValues[3]}" }

/** Script returning the number of the chapter on the screen of a novel's own page on WebNovel, or "" when none is there. */
internal const val WEB_NOVEL_CHAPTER_SCRIPT = """(function() {
  var at = '';
  document.querySelectorAll('[id^="content-"]').forEach(function(e) {
    if (/^content-\d+$/.test(e.id) && e.getBoundingClientRect().top < window.innerHeight / 2) at = e.id.substring(8);
  });
  return at;
})()"""
