package com.arvqa.novelreader.offline

import com.arvqa.novelreader.data.Discovery
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.OfflineDao
import com.arvqa.novelreader.data.isFollowed
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.data.webNovelAddress
import com.arvqa.novelreader.novels.CHAPTER
import java.net.URI
import kotlin.math.abs

/**
 * Whether the Next or Previous link of the chapter at [from] to [to] can lead to another chapter
 * of the novel: the same site and folder, but for their numbers. Both are normalized. A last
 * chapter's Next often leads to the novel's own page instead.
 */
internal fun mayFollow(from: String, to: String): Boolean =
    to != from && hostOf(to) == hostOf(from) && runCatching { shapeOf(to) == shapeOf(from) }.getOrDefault(false)

/** The site and folder of [url] with numbers blanked, so chapter 1 and chapter 250 look alike. */
private fun shapeOf(url: String): String {
    val uri = URI(webNovelAddress(url) ?: url)
    val folder = uri.rawPath.orEmpty().removeSuffix("/").substringBeforeLast('/', "")
    return uri.host + folder.replace(DIGITS, "#")
}

/**
 * Whether the page at [url] titled [title] is of the same novel as the chapter beside it, titled
 * [beside]. On a blog, whose addresses hold a date, Next leads to whatever was posted next, so both
 * have to name a chapter after the same words. Elsewhere Next stays in the novel.
 */
internal fun sameNovel(url: String, title: String?, beside: String?): Boolean {
    if (!DATED.containsMatchIn(url)) return true
    fun novel(text: String?) = text?.let { CHAPTER.find(it) }?.let { text.substring(0, it.range.first).trim().lowercase() }
    return novel(title) != null && novel(title) == novel(beside)
}

/**
 * The part of a chapter's address that all chapters of its novel share: what comes before the
 * chapter's number, or else its folder. Null when that doesn't name a novel, as in "/read/chapter-5".
 */
internal fun novelPart(url: String): String? {
    if ('?' in url) return null
    val address = (webNovelAddress(url) ?: url).substringAfter("://").removeSuffix("/")
    val path = address.indexOf('/')
    if (path < 0) return null
    val part = address.substring(0, CHAPTER_PART.find(address, path)?.range?.first ?: (address.lastIndexOf('/') + 1))
    val name = part.substring(path).trimEnd('/', '-', '_').substringAfterLast('/').lowercase()
    return part.takeIf { name.length > 2 && name !in NO_NAME }
}

/** The chapter's number, by its [title] or else its [url], or null when neither says. */
internal fun numberIn(title: String?, url: String): Double? =
    listOf(title.orEmpty(), url).firstNotNullOfOrNull { text -> CHAPTER_NUMBER.find(text)?.let { it.groupValues[1] + it.groupValues[2] }?.toDoubleOrNull() }

/** Whether chapters seem to be missing between [a] and [b], which are next to each other in the list. */
internal fun isGap(a: OfflineChapter, b: OfflineChapter): Boolean {
    val from = numberIn(a.title, a.url) ?: return false
    val to = numberIn(b.title, b.url) ?: return false
    return abs(to - from) > 1
}

/**
 * Where Next, or Previous unless [forward], leads from the listed chapter [row], whose page gives
 * [link] for it. A list made from the chapters opened can have gaps, so there the page's own link comes first.
 */
internal fun OfflineDao.beside(row: OfflineChapter, forward: Boolean, link: String?): String? {
    val listed = if (forward) next(row.novelId, row.listOrder) else previous(row.novelId, row.listOrder)
    val own = link?.let(::normalizeUrl)
    val follow = own?.takeIf { mayFollow(row.url, it) }
    if (novel(row.novelId)?.let(::isFollowed) != true) return listed ?: follow
    return follow
        ?: listed?.takeIf { url -> chapter(url)?.let { isGap(row, it) } == false }
        ?: own?.takeIf { isContinuation(row.url, it) { false } }
}

/**
 * Lists the chapter at [url], called [name], in novel [id], unless it is listed or a further page of one
 * that is: beside [prev] or [next] when those are listed, or else by its number. Returns whether it did.
 */
internal fun OfflineDao.listChapter(id: Long, url: String, name: String, prev: String? = null, next: String? = null): Boolean {
    // Most often it is listed, so the whole list is read only when it isn't.
    return chapter(url) == null && listAmong(listedRows(id), id, url, name, prev, next)
}

/** Lists [chapters], each an address and a name, as [listChapter] does one, but reads the novel's list only once. */
internal fun OfflineDao.listChapters(id: Long, chapters: List<Pair<String, String>>) {
    val rows = listedRows(id)
    chapters.forEach { (url, name) -> if (chapter(url) == null) listAmong(rows, id, url, name) }
}

/** A chapter in a novel's list, with its number, if it has one. */
private class Listed(val url: String, var order: Int, val number: Double?)

private fun OfflineDao.listedRows(id: Long): MutableList<Listed> =
    chaptersOf(id).filter { it.discovery == Discovery.Discovered }.sortedBy { it.listOrder }
        .mapTo(ArrayList()) { Listed(it.url, it.listOrder, numberIn(it.title, it.url)) }

/** Lists a chapter that isn't listed yet, unless it is a further page of one that is, and keeps [rows], the novel's list, up to date. */
private fun OfflineDao.listAmong(rows: MutableList<Listed>, id: Long, url: String, name: String, prev: String? = null, next: String? = null): Boolean {
    if (rows.any { isContinuation(it.url, url) { false } }) return false
    val number = numberIn(name, url)
    val order = rows.find { it.url == prev }?.let { it.order + 1 }
        ?: rows.find { it.url == next }?.order
        ?: number?.let { rows.lastOrNull { row -> row.number != null && row.number <= number } }?.let { it.order + 1 }
        ?: number?.let { rows.firstOrNull { row -> row.number != null } }?.order
        ?: rows.lastOrNull()?.let { it.order + 1 } ?: 0
    makeRoom(id, order)
    insertChapters(listOf(OfflineChapter(novelId = id, url = url, listOrder = order, title = name)))
    val after = rows.filter { it.order >= order }
    after.forEach { it.order++ }
    rows.add(rows.size - after.size, Listed(url, order, number))
    return true
}

/** A chapter page's heading as its name in the list, or "" when it doesn't read like a chapter's, such as the novel's own name. */
internal fun listTitle(heading: String?): String = heading?.takeIf { CHAPTER_TEXT.containsMatchIn(it) }.orEmpty()

private val CHAPTER_TEXT = Regex("\\d|chapter|episode|prologue|epilogue|第.{1,8}[章话話回节節]|序章|番外", RegexOption.IGNORE_CASE)
internal val DATED = Regex("/20\\d\\d/\\d\\d/")
private val DIGITS = Regex("\\d+")
private val CHAPTER_PART = Regex("(chapters?|episodes?|\\bch|\\bep)([\\s._-]*\\d|/)", RegexOption.IGNORE_CASE)
private val CHAPTER_NUMBER = Regex("(?:chapter|episode|\\bch|\\bep)[\\s._-]*(\\d+(?:\\.\\d+)?)|第\\s*(\\d+)", RegexOption.IGNORE_CASE)
internal val NO_NAME = setOf("read", "reader", "novel", "novels", "book", "books", "story", "stories", "series", "fiction", "chapter", "chapters")
