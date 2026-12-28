package com.arvqa.novelreader.novels

import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.extract.ChapterExtractor
import com.arvqa.novelreader.extract.ExtractionResult
import com.arvqa.novelreader.extract.MAX_PAGE_CHARS
import com.arvqa.novelreader.offline.ChapterIndex
import com.arvqa.novelreader.offline.MIN_CHAPTERS
import com.arvqa.novelreader.offline.isContinuation
import com.arvqa.novelreader.offline.listTitle
import java.net.URI
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/** What a web page is, as far as the shelf cares. */
sealed interface PageKind {
    /** A page that lists a novel's chapters: a novel's index. */
    class Index(val title: String, val chapters: List<String>) : PageKind

    /**
     * A chapter named [name] of the novel [title]. [index] is the address of its novel's index, when the
     * page links to one; [prev] and [next] are the chapters beside it.
     */
    class Chapter(val title: String, val name: String, val index: String?, val prev: String?, val next: String?) : PageKind {
        val near get() = listOfNotNull(prev, next)
    }

    data object Other : PageKind
}

/** What the page at [url] is, from its [html] as rendered. A site's front page is never a novel's index. */
fun pageKind(html: String, url: String): PageKind {
    if (html.length > MAX_PAGE_CHARS) return PageKind.Other
    val path = runCatching { URI(url).path }.getOrNull().orEmpty().trim('/')
    if (path.isEmpty()) return PageKind.Other
    val doc = Jsoup.parse(html, url)
    val chapterLike = CHAPTER.containsMatchIn(doc.title()) || CHAPTER.containsMatchIn(path)
    if (chapterLike) {
        val chapter = (ChapterExtractor.extract(html, url) as? ExtractionResult.Success)?.chapter
        if (chapter != null) {
            val name = listTitle(chapter.chapterTitle).ifEmpty { doc.title().split(SEPARATOR).firstOrNull { CHAPTER.containsMatchIn(it) }.orEmpty().trim() }
            return PageKind.Chapter(
                novelOfChapter(doc), name, ChapterIndex.indexOf(html, url), chapter.prevUrl?.let(::normalizeUrl), chapter.nextUrl?.let(::normalizeUrl),
            )
        }
    }
    val chapters = ChapterIndex.read(html, url).chapters.filter { !it.offSite }
    return if (chapters.size >= MIN_CHAPTERS) PageKind.Index(novelTitle(doc), chapters.map { it.url }) else PageKind.Other
}

/** Whether the unlisted [page] at [url] belongs to the novel with this [indexUrl], whose list says [isChapter]. */
fun belongsTo(page: PageKind.Chapter, url: String, indexUrl: String, placeUrl: String?, isChapter: (String) -> Boolean): Boolean =
    page.index == indexUrl || page.near.any { it == placeUrl || isChapter(it) } ||
        placeUrl != null && isContinuation(placeUrl, normalizeUrl(url), isChapter)

internal val CHAPTER = Regex("(chapter|episode|\\bch|\\bep)[\\s._-]*\\d|第.{1,8}[章话話回节節]", RegexOption.IGNORE_CASE)
private val SEPARATOR = Regex("\\s+[|–—:·»-]+\\s+")

internal fun novelTitle(html: String): String = novelTitle(Jsoup.parse(html))

/** The name of a chapter page's novel: the first part of the page's title that isn't the chapter's. */
private fun novelOfChapter(doc: Document): String {
    val parts = doc.title().split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }
    return parts.firstOrNull { !CHAPTER.containsMatchIn(it) } ?: parts.firstOrNull().orEmpty()
}

/** The name of the page's novel: its heading, when the page's title starts with it, or the first part of the title. */
private fun novelTitle(doc: Document): String {
    val title = doc.selectFirst("meta[property=og:title]")?.attr("content")?.ifBlank { null } ?: doc.title()
    val headings = doc.select("h1").map { it.text().trim() }.filter { it.isNotEmpty() }
    return headings.firstOrNull { title.isBlank() || title.startsWith(it, ignoreCase = true) } ?: title.split(SEPARATOR).first().trim()
}
