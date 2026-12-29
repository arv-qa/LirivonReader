package com.arvqa.novelreader.novels

import com.arvqa.novelreader.data.normalizeUrl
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

/** What a novel's own page says: the addresses that may be its cover, the likeliest first, and its [status]. */
class NovelPage(val covers: List<String>, val status: SiteStatus?)

/** Reads the novel's page at [url] from its [html] as rendered. */
fun novelPage(html: String, url: String): NovelPage {
    if (html.length > MAX_PAGE_CHARS) return NovelPage(emptyList(), null)
    val doc = Jsoup.parse(html, url)
    // Some sites draw a banner for the first, so the picture's shape decides once it is loaded.
    val covers = listOfNotNull(doc.selectFirst("meta[property=og:image]")?.absUrl("content")) + bookImages(doc) +
        listOfNotNull(doc.selectFirst("meta[name=image]")?.absUrl("content"))
    return NovelPage(covers.filter { it.isNotEmpty() }.distinct(), labelledStatus(doc) ?: statusBadge(doc))
}

/** The pictures the page's data for search engines gives for a book. */
private fun bookImages(doc: Document): List<String> {
    val found = ArrayList<String>()
    fun image(value: Any?) {
        when (value) {
            is String -> found += value
            is JSONObject -> image(value.opt("url"))
            is JSONArray -> image(value.opt(0))
        }
    }
    fun visit(value: Any?) {
        when (value) {
            is JSONArray -> for (i in 0 until value.length()) visit(value.opt(i))
            is JSONObject -> if (value.opt("@type") == "Book") image(value.opt("image")) else visit(value.opt("@graph"))
        }
    }
    doc.select("script[type=application/ld+json]").forEach { script -> runCatching { visit(JSONTokener(script.data()).nextValue()) } }
    return found.mapNotNull { runCatching { URI(doc.baseUri()).resolve(it).toString() }.getOrNull() }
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
private val STATUS = Regex("^.*?status", RegexOption.IGNORE_CASE)
private val NUMBER_BEFORE = Regex("^\\d+-")
private val NUMBER_AFTER = Regex("-(chapter-)?\\d+([.-]\\d+)?$")
private val NOVELS = Regex("/(novels?|series|books?|fiction|story)/", RegexOption.IGNORE_CASE)
