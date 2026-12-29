package com.arvqa.novelreader.novels

import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.data.webNovelBook
import com.arvqa.novelreader.data.webNovelChapter
import com.arvqa.novelreader.extract.MAX_PAGE_CHARS
import com.arvqa.novelreader.offline.DATED
import com.arvqa.novelreader.offline.NO_NAME
import com.arvqa.novelreader.offline.hostOf
import java.net.URI
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

/** How far a novel's author is with it, as its site says. Not to be mixed up with the reader's own [com.arvqa.novelreader.library.ReadingStatus]. */
enum class SiteStatus(val label: String, words: String) {
    Ongoing("Novel ongoing", "ongoing|on-going|publishing"),
    Completed("Novel completed", "completed?|finished"),
    Hiatus("Novel on hiatus", "hiatus|on hold|paused"),
    Dropped("Novel dropped", "dropped|cancell?ed|discontinued"),
    ;

    private val words = Regex("\\b($words)\\b", RegexOption.IGNORE_CASE)

    companion object {
        /** The one status [text] names, or null when it names none or a choice of them. */
        fun of(text: String): SiteStatus? = entries.filter { it.words.containsMatchIn(text) }.singleOrNull()

        /** The status saved as [name], or null for none or one this version doesn't know. */
        fun from(name: String?): SiteStatus? = entries.firstOrNull { it.name == name }
    }
}

/** What a novel's own page says: the addresses that may be its cover, the likeliest first, its [status], and a [summary] of what it is about. */
class NovelPage(val covers: List<String>, val status: SiteStatus?, val summary: String?)

/** Reads the novel's page at [url] from its [html] as rendered. */
fun novelPage(html: String, url: String): NovelPage {
    if (html.length > MAX_PAGE_CHARS) return NovelPage(emptyList(), null, null)
    val doc = Jsoup.parse(html, url)
    val books = booksIn(doc)
    // Some sites draw a banner for the first, so the picture's shape decides once it is loaded.
    // The picture that WebNovel's phone site names there is gone.
    val covers = listOfNotNull(webNovelBook(url)?.let { "https://book-pic.webnovel.com/bookcover/$it?imageMogr2/thumbnail/600x" }) +
        listOfNotNull(doc.selectFirst("meta[property=og:image]")?.absUrl("content")) + bookImages(books, url) +
        listOfNotNull(doc.selectFirst("meta[name=image]")?.absUrl("content"))
    return NovelPage(covers.filter { it.isNotEmpty() }.distinct(), labelledStatus(doc) ?: statusBadge(doc), summaryIn(doc, books))
}

/** The pictures of [books], as addresses on the page at [url]. */
private fun bookImages(books: List<JSONObject>, url: String): List<String> {
    val found = ArrayList<String>()
    fun image(value: Any?) {
        when (value) {
            is String -> found += value
            is JSONObject -> image(value.opt("url"))
            is JSONArray -> image(value.opt(0))
        }
    }
    books.forEach { image(it.opt("image")) }
    return found.mapNotNull { runCatching { URI(url).resolve(it).toString() }.getOrNull() }
}

/** The books in the page's data for search engines. */
private fun booksIn(doc: Document): List<JSONObject> {
    val found = ArrayList<JSONObject>()
    fun visit(value: Any?) {
        when (value) {
            is JSONArray -> for (i in 0 until value.length()) visit(value.opt(i))
            is JSONObject -> if (value.opt("@type") == "Book") found += value else visit(value.opt("@graph"))
        }
    }
    doc.select("script[type=application/ld+json]").forEach { script -> runCatching { visit(JSONTokener(script.data()).nextValue()) } }
    return found
}

/**
 * What the novel is about, with an empty line between paragraphs, or null when the page doesn't say. The data for
 * search engines is surely about this novel but often cut short, so the page's own text goes before it when it begins alike.
 */
private fun summaryIn(doc: Document, books: List<JSONObject>): String? {
    val book = books.firstNotNullOfOrNull { long(paragraphs(Jsoup.parseBodyFragment(it.optString("description")).body())) }
    // Other novels, with summaries of their own, come after this one's.
    val marked = doc.body().select(SUMMARY).firstNotNullOfOrNull { if (it.closest(NOT_A_SUMMARY) == null) long(paragraphs(it)) else null }
    val headed = doc.body().select(":matchesOwn($SUMMARY_HEADING)").firstNotNullOfOrNull { heading -> heading.nextElementSibling()?.let { long(paragraphs(it)) } }
    fun start(text: String) = text.filter(Char::isLetterOrDigit).take(30)
    val summary = when {
        book != null -> listOfNotNull(book, marked, headed).filter { start(it) == start(book) }.maxBy { it.length }
        else -> marked ?: headed ?: listOf("meta[property=og:description]", "meta[name=description]")
            .firstNotNullOfOrNull { doc.selectFirst(it)?.attr("content")?.trim()?.let(::long)?.takeUnless(ADVERT::containsMatchIn) }
    }
    return summary?.take(MAX_SUMMARY_CHARS)
}

/** [text], unless it is too short to be a summary. */
private fun long(text: String) = text.takeIf { it.length >= MIN_SUMMARY_CHARS }

private fun paragraphs(element: Element): String {
    val copy = element.clone()
    copy.select("script, style, button").remove()
    // Reading the text turns a page's own line breaks into spaces, but leaves this mark.
    copy.select("br, p, div, li").forEach { it.before(TextNode(PARAGRAPH)) }
    return copy.text().split(PARAGRAPH).map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n\n")
}

/** The status beside the word "Status", which is inside the same element or in the one after it. */
private fun labelledStatus(doc: Document): SiteStatus? = doc.body().select(":matchesOwn($LABEL)").firstNotNullOfOrNull { label ->
    val after = listOf(
        label.text().replaceFirst(STATUS, ""),
        (label.nextSibling() as? TextNode)?.text().orEmpty(),
        label.nextElementSibling()?.text().orEmpty(),
        label.parent()?.nextElementSibling()?.text().orEmpty(),
    ).firstOrNull { text -> text.any(Char::isLetter) }.orEmpty()
    after.takeIf { it.length <= MAX_STATUS_CHARS }?.let(SiteStatus::of)
}

/** The status in a badge of its own, when all such badges agree. Links and buttons are about other novels or the reader's own list. */
private fun statusBadge(doc: Document): SiteStatus? = doc.body().select(":matchesOwn($BADGE)")
    .filter { it.children().isEmpty() && it.closest(NOT_A_BADGE) == null }
    .mapNotNull { SiteStatus.of(it.text()) }.distinct().singleOrNull()

/**
 * The address of the novel's own page, among the links of its chapter's page [doc] at [url]: the
 * folder the chapter is in, or a page with the novel's name in the chapter's address. Null when there is none.
 */
internal fun novelLink(doc: Document, url: String): String? {
    val here = normalizeUrl(url)
    if (DATED.containsMatchIn(here)) return null
    // Its phone site has no such link.
    if (webNovelChapter(here) != null) return here.substringBeforeLast('/')
    val links = doc.select("a[href]").map { it.absUrl("href") }.filter { hostOf(it) == hostOf(here) }
        .map { normalizeUrl(it).substringBefore('?').removeSuffix("/") }.distinct()
        .filter { link -> nameIn(link).let { it.length > 2 && it !in NO_NAME && !CHAPTER.containsMatchIn(it) } }
    links.filter { here.startsWith("$it/") }.maxByOrNull { it.length }?.let { return it }
    val names = here.substringAfter("://").split('/').drop(1).flatMap { part ->
        val name = part.lowercase()
        listOf(name, name.replace(NUMBER_BEFORE, ""), name.replace(NUMBER_AFTER, ""))
    }
    val named = links.filter { nameIn(it) in names && it != here.removeSuffix("/") }
    return named.firstOrNull { NOVELS.containsMatchIn(it) } ?: named.firstOrNull()
}

/** The last part of an address, without a web page's ending. */
private fun nameIn(link: String) = link.substringAfter("://").substringAfter('/', "").substringAfterLast('/').removeSuffix(".html").lowercase()

private const val LABEL = "(?i)^\\s*(novel |series )?status\\s*(:.*)?$"
private const val BADGE = "(?i)^\\s*(ongoing|completed|hiatus|dropped)\\s*$"
private const val NOT_A_BADGE = "a, button, select, label, nav, header, footer, [role=menu], [role=listbox], [role=dialog]"
private const val MAX_STATUS_CHARS = 40
private const val SUMMARY = "[itemprop=description], [class*=synopsis], [class*=summary], [class*=desc], [id*=synopsis], [id*=summary], [id*=desc]"
private const val SUMMARY_HEADING = "(?i)^\\s*(synopsis|summary|description)\\s*:?\\s*$"
private const val NOT_A_SUMMARY = "a, button, nav, header, footer, aside, form, [role=dialog]"
private const val MIN_SUMMARY_CHARS = 40
private const val MAX_SUMMARY_CHARS = 5000
private const val PARAGRAPH = "\u2029"
private val ADVERT = Regex("\\bread\\b.*\\b(online|free)\\b", RegexOption.IGNORE_CASE)
private val STATUS = Regex("^.*?status", RegexOption.IGNORE_CASE)
private val NUMBER_BEFORE = Regex("^\\d+-")
private val NUMBER_AFTER = Regex("-(chapter-)?\\d+([.-]\\d+)?$")
private val NOVELS = Regex("/(novels?|series|books?|fiction|story)/", RegexOption.IGNORE_CASE)
