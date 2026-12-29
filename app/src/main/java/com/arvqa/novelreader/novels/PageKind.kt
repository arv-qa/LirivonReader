package com.arvqa.novelreader.novels

import com.arvqa.novelreader.books.linkIn
import com.arvqa.novelreader.data.isWebUrl
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.data.webNovelNames
import com.arvqa.novelreader.extract.ChapterExtractor
import com.arvqa.novelreader.extract.ExtractionResult
import com.arvqa.novelreader.extract.MAX_PAGE_CHARS
import com.arvqa.novelreader.offline.listTitle
import java.net.URI
import org.jsoup.Jsoup

/** What a web page is, as far as the shelf cares. */
sealed interface PageKind {
    /** A chapter named [name] of the novel [title]. [prev] and [next] are the chapters beside it, and [novel] the novel's own page. */
    class Chapter(val title: String, val name: String, val prev: String?, val next: String?, val novel: String? = null) : PageKind

    data object Other : PageKind
}

/** What the page at [url] is, from its [html] as rendered. */
fun pageKind(html: String, url: String): PageKind {
    if (html.length > MAX_PAGE_CHARS) return PageKind.Other
    val path = runCatching { URI(url).path }.getOrNull().orEmpty().trim('/')
    if (path.isEmpty()) return PageKind.Other
    val doc = Jsoup.parse(html, url)
    val title = doc.title()
    if (!CHAPTER.containsMatchIn(title) && !CHAPTER.containsMatchIn(path)) return PageKind.Other
    val chapter = (ChapterExtractor.extract(doc, url) as? ExtractionResult.Success)?.chapter ?: return PageKind.Other
    val names = webNovelNames(title)
    val name = names?.second ?: listTitle(chapter.chapterTitle).ifEmpty { chapterName(title) }
    return PageKind.Chapter(names?.first ?: novelOfChapter(title), name, chapter.prevUrl?.let(::normalizeUrl), chapter.nextUrl?.let(::normalizeUrl), novelLink(doc, url))
}

/** The part of a page's [title] that names a chapter, or "". */
internal fun chapterName(title: String): String = webNovelNames(title)?.second ?: title.split(SEPARATOR).firstOrNull { CHAPTER.containsMatchIn(it) }.orEmpty().trim()

internal val CHAPTER = Regex("(chapter|episode|\\bch|\\bep)[\\s._-]*\\d|第.{1,8}[章话話回节節]", RegexOption.IGNORE_CASE)
private val SEPARATOR = Regex("\\s+[|–—:·»-]+\\s+")

/** An address typed or pasted as a page of a novel, or null when it isn't one. */
internal fun pageAddress(text: String): String? = linkIn(text)?.takeIf(::isWebUrl)

/** The name of a chapter page's novel: the first part of the page's [title] that isn't the chapter's. */
private fun novelOfChapter(title: String): String {
    val parts = title.split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }
    return parts.firstOrNull { !CHAPTER.containsMatchIn(it) } ?: parts.firstOrNull().orEmpty()
}
