package com.arvqa.novelreader.novels

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arvqa.novelreader.books.linkIn
import com.arvqa.novelreader.browser.BrowseMode
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.OfflineDao
import com.arvqa.novelreader.data.OfflineNovel
import com.arvqa.novelreader.data.isWebUrl
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.offline.ChapterError
import com.arvqa.novelreader.offline.ChapterIndex
import com.arvqa.novelreader.offline.MIN_CHAPTERS
import com.arvqa.novelreader.offline.Page
import com.arvqa.novelreader.offline.discover
import com.arvqa.novelreader.offline.errorText
import com.arvqa.novelreader.offline.hostOf
import com.arvqa.novelreader.offline.mergeChapters
import com.arvqa.novelreader.offline.problemOf

/** What came of adding a novel. */
sealed interface Added {
    /** The novel is on the shelf; [already] says it was before. [placed] is false when the chapter it was added from isn't in its list. */
    data class Novel(val id: Long, val already: Boolean, val placed: Boolean) : Added

    /** The page is a chapter that doesn't link to its index, so the reader has to give the index. */
    data object NeedsIndex : Added

    data class Failed(val reason: String) : Added
}

/** A chapter of a shelved [novel] and its [number] in the list, counted from 1, or 0 for a place the reader set on an unlisted page. */
class Listed(val novel: OfflineNovel, val number: Int, val title: String?)

/**
 * The novels on the Web Novels shelf, in the tables of the offline library: each is an index
 * page with its list of chapters, and where the reader stopped. [load] renders a page out of
 * sight, and [transaction] runs database work as one step. Everything here reads the database
 * or the network on the calling thread, so call it off the main thread.
 */
class Shelf(private val dao: OfflineDao, private val load: (String) -> Page, private val transaction: (() -> Unit) -> Unit) {

    /** The novel whose list is being read again, or null. */
    var refreshing by mutableStateOf<Long?>(null)
        private set

    /**
     * Adds the novel whose index is at [address], reading its title and chapter list and no
     * chapter. An address of a chapter leads to the index its page links to. [page] is the page
     * at [address] when it is open already. [chapterUrl] is the chapter the reader is in, which
     * becomes their place when the list has it. A novel on the shelf already is not added twice.
     */
    fun add(address: String, page: Page? = null, chapterUrl: String? = null, now: Long = System.currentTimeMillis()): Added {
        val key = normalizeUrl(address)
        // Listed already, by its index or one of its chapters.
        (dao.novelAt(key) ?: dao.novelWith(key))?.takeIf { dao.chapterUrls(it.id).isNotEmpty() }?.let { return shelve(it, chapterUrl) }

        val first = page ?: load(address)
        problemOf(first, first.url)?.let { return Added.Failed(problemText(it)) }
        var index = normalizeUrl(first.url)
        var place = chapterUrl
        var known: Page? = first
        val kind = pageKind(first.html, first.url)
        if (kind is PageKind.Chapter) {
            place = place ?: first.url
            index = kind.index ?: return Added.NeedsIndex
            known = null
            dao.novelAt(index)?.takeIf { dao.chapterUrls(it.id).isNotEmpty() }?.let { return shelve(it, place) }
        }
        var title = known?.let { novelTitle(it.html) }
        val found = discover(index, { url ->
            val open = known
            val loaded = if (open != null && normalizeUrl(url) == index) open else load(url)
            if (title == null) title = novelTitle(loaded.html)
            loaded
        })
        found.problem?.let { return Added.Failed(problemText(it)) }
        val onSite = found.chapters.filter { !it.offSite }
        SessionLog.log("Add a novel: ${onSite.size} chapters on ${found.pages} pages, stopped by ${found.stop}")
        if (onSite.isEmpty()) {
            return if (place != null && known == null) Added.NeedsIndex
            else Added.Failed("No chapter list was found on this page. Use the address of the page that lists the novel's chapters.")
        }
        // The same novel by another address: its chapters are listed already.
        val owners = onSite.mapNotNull { dao.chapter(it.url)?.novelId }
        val owner = owners.groupingBy { it }.eachCount().maxByOrNull { it.value }?.takeIf { it.value * 2 > onSite.size }?.key
        var id = 0L
        transaction {
            id = owner ?: dao.novelAt(index)?.id
                ?: dao.insertNovel(OfflineNovel(title = title?.ifBlank { null }, siteDomain = hostOf(index).orEmpty(), indexUrl = index, updatedAt = now))
            merge(id, mergeChapters(id, dao.chaptersOf(id), found.chapters))
        }
        return shelve(checkNotNull(dao.novel(id)), place)
    }

    private fun merge(id: Long, rows: List<OfflineChapter>) {
        val (new, known) = rows.partition { it.id == 0L }
        dao.insertChapters(new)
        dao.updateChapters(known)
    }

    private fun shelve(novel: OfflineNovel, chapterUrl: String?): Added {
        dao.shelve(novel.id)
        val chapter = chapterUrl?.let { url -> dao.chapter(normalizeUrl(url))?.takeIf { it.novelId == novel.id } }
        dao.adoptProgress()
        if (chapter != null && dao.novel(novel.id)?.placeUrl != chapter.url) {
            dao.setPlace(novel.id, chapter.url, chapter.title, BrowseMode.Normal.name, null, 0f, System.currentTimeMillis())
        }
        return Added.Novel(novel.id, already = novel.onShelf, placed = chapterUrl == null || chapter != null)
    }

    /** Reads the novel's chapter list again. Returns how many chapters are new, or null when the list couldn't be read. */
    fun refresh(id: Long): Int? {
        val novel = dao.novel(id) ?: return null
        refreshing = id
        try {
            val found = discover(novel.indexUrl, load)
            if (found.problem != null || found.chapters.none { !it.offSite }) return null
            var added = 0
            transaction {
                val before = dao.chaptersOf(id)
                val rows = mergeChapters(id, before, found.chapters)
                added = rows.count { it.id == 0L }
                merge(id, rows)
            }
            SessionLog.log("Check for new chapters: $added new of ${found.chapters.size}")
            return added
        } finally {
            refreshing = null
        }
    }

    /** The shelved novel that the chapter at [url] belongs to, and which chapter it is, or null. */
    fun find(url: String): Listed? {
        val key = normalizeUrl(url)
        val novel = dao.novelWith(key) ?: return null
        return Listed(novel, dao.numberOf(novel.id, key), dao.chapter(key)?.title)
    }

    /**
     * Keeps the reader's place in the novel that the chapter at [url] belongs to: [text] is at
     * the top, [percent] of the way through. A page that no shelved novel lists changes nothing.
     */
    fun savePlace(url: String, title: String?, mode: BrowseMode, text: String?, percent: Float, now: Long = System.currentTimeMillis()) {
        val key = normalizeUrl(url)
        val novel = dao.novelWith(key) ?: return
        dao.setPlace(novel.id, key, dao.chapter(key)?.title ?: title, mode.name, text, percent.coerceIn(0f, 1f), now)
    }

    /** The shelved novel that most of an index page's [chapters] belong to, or null. */
    fun ownerOf(chapters: List<String>): OfflineNovel? {
        val owner = chapters.take(SAMPLE).mapNotNull { dao.novelWith(it)?.id }.groupingBy { it }.eachCount().maxByOrNull { it.value } ?: return null
        return if (owner.value * 2 > chapters.take(SAMPLE).size) dao.novel(owner.key) else null
    }

    private fun problemText(error: ChapterError): String = when (error) {
        ChapterError.Captcha, ChapterError.SignIn, ChapterError.Forbidden ->
            "The page couldn't be read: ${errorText(error)}. Open the page here, get past that, and tap Add novel."
        else -> "The page couldn't be read: ${errorText(error)}."
    }
}

/** Gives each novel on the shelf that has no place yet the place and status it had in Reader Mode. */
fun OfflineDao.adoptProgress() {
    for (novel in shelved().filter { it.placeUrl == null }) {
        val last = lastRead(novel.id) ?: continue
        setPlace(novel.id, last.chapterUrl, last.chapterTitle, BrowseMode.Reader.name, null, last.percent, last.updatedAt)
        if (novel.status == null) statusOf(last.siteDomain, last.novelTitle.orEmpty())?.let { setStatus(novel.id, it) }
    }
}

/** How many chapters of a page's list are enough to tell whose they are. */
private const val SAMPLE = 40

/** An address typed or pasted as a novel's index, or null when it isn't one. */
internal fun indexAddress(text: String): String? = linkIn(text)?.takeIf(::isWebUrl)
