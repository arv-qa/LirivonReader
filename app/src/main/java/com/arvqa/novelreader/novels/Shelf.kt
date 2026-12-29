package com.arvqa.novelreader.novels

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arvqa.novelreader.browser.BrowseMode
import com.arvqa.novelreader.data.Discovery
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.OfflineDao
import com.arvqa.novelreader.data.OfflineNovel
import com.arvqa.novelreader.data.isFollowed
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.offline.ChapterError
import com.arvqa.novelreader.offline.Page
import com.arvqa.novelreader.offline.beside
import com.arvqa.novelreader.offline.errorText
import com.arvqa.novelreader.offline.hostOf
import com.arvqa.novelreader.offline.isContinuation
import com.arvqa.novelreader.offline.listChapter
import com.arvqa.novelreader.offline.listChapters
import com.arvqa.novelreader.offline.mayFollow
import com.arvqa.novelreader.offline.novelPart
import com.arvqa.novelreader.offline.numberIn
import com.arvqa.novelreader.offline.problemOf
import com.arvqa.novelreader.offline.sameNovel
import java.net.URI
import kotlin.concurrent.thread

/** What came of adding a novel. */
sealed interface Added {
    /** The novel is on the shelf; [already] says it was before. */
    data class Novel(val id: Long, val already: Boolean) : Added

    /** The page isn't a chapter, which is what a novel is added from. */
    data object NotAChapter : Added

    data class Failed(val reason: String) : Added
}

/** The novel being refreshed, counted from 1, out of [total]. */
class RefreshProgress(val at: Int, val total: Int)

/** A chapter of a shelved [novel] and its [number] in the list, counted from 1, or 0 for a place the reader set on an unlisted page. */
class Listed(val novel: OfflineNovel, val number: Int, val title: String?)

/**
 * The novels on the Web Novels shelf, in the tables of the offline library: each is the list of
 * the chapters opened or downloaded so far, and where the reader stopped. [load] renders a page out of
 * sight, [saveCover] keeps the first picture of a list of addresses that can be a novel's cover, and [transaction] runs database work as one step. Everything here reads the database
 * or the network on the calling thread, so call it off the main thread.
 */
class Shelf(
    private val dao: OfflineDao,
    private val load: (String) -> Page,
    private val saveCover: (id: Long, addresses: List<String>) -> Boolean = { _, _ -> false },
    private val transaction: (() -> Unit) -> Unit,
) {

    /** The novel being checked for a new chapter, or null. */
    var refreshing by mutableStateOf<Long?>(null)
        private set

    /**
     * Adds the novel of the chapter at [address], which becomes the reader's place. Its list is
     * that chapter and the ones of the novel opened before; [grow] and downloads add to it.
     * [page] is the page at [address] when it is open already. A novel on the shelf already is not added twice.
     */
    fun add(address: String, page: Page? = null, now: Long = System.currentTimeMillis()): Added {
        val key = normalizeUrl(address)
        (dao.novelAt(key) ?: dao.novelWith(key))?.takeIf { dao.chapterUrls(it.id).isNotEmpty() }?.let { return shelve(it, key) }

        val first = page ?: load(address)
        problemOf(first, first.url)?.let { return Added.Failed(problemText(it)) }
        val kind = pageKind(first.html, first.url) as? PageKind.Chapter ?: return Added.NotAChapter
        val url = normalizeUrl(first.url)
        novelOf(url, kind, null)?.let {
            grow(url, kind, it.id)
            return shelve(it, url)
        }
        // The chapter may be listed by a novel that isn't on the shelf.
        var id = dao.chapter(url)?.novelId ?: 0L
        if (id == 0L) {
            transaction {
                id = dao.novelAt(url)?.id
                    ?: dao.insertNovel(OfflineNovel(title = kind.title.ifBlank { null }, siteDomain = hostOf(url).orEmpty(), indexUrl = url, updatedAt = now, pageUrl = kind.novel))
                dao.listChapter(id, url, kind.name)
                dao.listChapters(id, openedBefore(url))
            }
        }
        SessionLog.log("Add a novel: ${dao.chapterUrls(id).size} chapters opened so far")
        return shelve(checkNotNull(dao.novel(id)), url)
    }

    /** The other chapters of the novel of the chapter at [url] that the reader has opened, with their names, the first opened first. */
    private fun openedBefore(url: String): List<Pair<String, String>> {
        val novel = novelPart(url) ?: return emptyList()
        return dao.openedPages().sortedBy { it.at }
            .map { normalizeUrl(it.url) to chapterName(it.title.orEmpty()) }
            .filter { (opened, name) -> novelPart(opened) == novel && numberIn(name, opened) != null }
            // A page can be there with and without a name.
            .sortedBy { (_, name) -> name.isEmpty() }.distinctBy { it.first }
    }

    /** Puts [novel] on the shelf, with the chapter at [url] as the reader's place when its list has it. */
    private fun shelve(novel: OfflineNovel, url: String): Added {
        dao.shelve(novel.id)
        val chapter = dao.chapter(url)?.takeIf { it.novelId == novel.id }
        dao.adoptProgress()
        if (chapter != null && dao.novel(novel.id)?.placeUrl != chapter.url) {
            dao.setPlace(novel.id, chapter.url, chapter.title, BrowseMode.Normal.name, null, 0f, System.currentTimeMillis())
        }
        return Added.Novel(novel.id, already = novel.onShelf)
    }

    /**
     * The shelved novel that the chapter [page] at [url] belongs to, listed or not, or null: one that lists
     * it or a chapter beside it, or whose chapters have addresses like its own. [reading] is the novel being read, which goes first.
     */
    fun novelOf(url: String, page: PageKind.Chapter, reading: Long?): OfflineNovel? {
        val key = normalizeUrl(url)
        dao.novelWith(key)?.let { return it }
        val near = listOfNotNull(page.prev, page.next).mapNotNull(dao::chapter)
            .find { mayFollow(it.url, key) && sameNovel(key, page.name, it.title) }
        near?.let { dao.novel(it.novelId) }?.takeIf { it.onShelf }?.let { return it }
        val part = novelPart(key)
        return dao.shelved().sortedByDescending { it.id == reading }.find { novel ->
            val first = dao.next(novel.id, Int.MIN_VALUE)
            // A novel from an old backup has no chapters yet, only its address.
            if (first == null) novel.id == reading && hostOf(novel.indexUrl) == hostOf(key)
            else part != null && novelPart(first) == part || novel.placeUrl?.let { at -> isContinuation(at, key) { false } } == true
        }
    }

    /** Adds the chapter [page] at [url], open in the reader, to the list of novel [id] in its order. */
    fun grow(url: String, page: PageKind.Chapter, id: Long): Boolean = dao.listChapter(id, normalizeUrl(url), page.name, page.prev, page.next)

    /** Whether the page of the chapter at [url] may lead on where the list doesn't: at either end, or anywhere in a list of the chapters opened. */
    fun leadsOn(url: String): Boolean {
        val row = dao.chapter(normalizeUrl(url)) ?: return false
        return dao.novel(row.novelId)?.let(dao::isFollowed) == true ||
            dao.previous(row.novelId, row.listOrder) == null || dao.next(row.novelId, row.listOrder) == null
    }

    /** Where Previous and Next lead from the listed chapter at [url], which shows [page], or null when it couldn't be read. */
    fun beside(url: String, page: PageKind.Chapter?): Pair<String?, String?> {
        val row = dao.chapter(normalizeUrl(url)) ?: return null to null
        return dao.beside(row, forward = false, page?.prev) to dao.beside(row, forward = true, page?.next)
    }

    /**
     * Whether novel [id] has a chapter after the last one listed, or null when that couldn't be found
     * out. It isn't listed until the reader opens it.
     */
    fun hasNext(id: Long): Boolean? {
        val last = lastOf(id) ?: return null
        refreshing = id
        val next = try {
            nextAfter(id, last)
        } finally {
            refreshing = null
        }
        if (next == true) dao.setLedOn(id, last.url) else if (next == false) dao.setEnd(id, last.url)
        return next
    }

    private fun lastOf(id: Long): OfflineChapter? = dao.chaptersOf(id).filter { it.discovery == Discovery.Discovered }.maxByOrNull { it.listOrder }

    /** What [hasNext] says of novel [id], whose [last] listed chapter this is. */
    private fun nextAfter(id: Long, last: OfflineChapter): Boolean? {
        var url = last.url
        // The chapter can go on over a few pages before Next leads to another.
        repeat(MAX_PARTS) {
            val page = load(url)
            if (problemOf(page, url) != null) return null
            val chapter = pageKind(page.html, page.url) as? PageKind.Chapter ?: return null
            chapter.novel?.let { dao.setPage(id, it) }
            val next = chapter.next ?: return false
            if (!isContinuation(last.url, next) { false }) {
                if (!mayFollow(last.url, next) || dao.chapter(next) != null) return false
                val after = load(next)
                problemOf(after, next)?.let { return if (it.retry || it.pause) null else false }
                val kind = pageKind(after.html, after.url) as? PageKind.Chapter ?: return false
                return sameNovel(next, kind.name, last.title)
            }
            url = next
        }
        return null
    }

    /** How far [refreshAll] is, or null while it isn't running. */
    var refreshingAll by mutableStateOf<RefreshProgress?>(null)
        private set

    @Volatile private var stopped = false

    /** Runs [refreshEach] by itself, then calls [done] off the main thread with what came of it, in a few words. */
    fun refreshAll(done: (String) -> Unit) {
        if (refreshingAll != null) return
        stopped = false
        refreshingAll = RefreshProgress(0, 0)
        thread(name = "refresh-all") {
            val result = runCatching { refreshEach() }.onFailure { SessionLog.log("Refresh all failed: ${it.javaClass.simpleName}", it) }
            refreshingAll = null
            done(result.getOrDefault("The novels couldn't be refreshed"))
        }
    }

    /** Ends [refreshAll] after the novel it is at. */
    fun stopRefreshing() {
        stopped = true
    }

    /** Looks for a new chapter of each novel on the shelf, the last read first, and reads its details again. */
    internal fun refreshEach(): String {
        val novels = dao.shelved().sortedByDescending { it.readAt ?: 0 }
        var read = 0
        var failed = 0
        for (novel in novels) {
            if (stopped) break
            refreshingAll = RefreshProgress(read + failed + 1, novels.size)
            if (runCatching { refresh(novel) }.getOrDefault(false)) read++ else failed++
        }
        val new = dao.shelved().count { it.endUrl != null && it.endUrl == it.ledOnUrl && it.endUrl == lastOf(it.id)?.url }
        SessionLog.log("Refresh all: $read of ${novels.size} read, $failed not, $new with a new chapter")
        return listOfNotNull(
            "Refreshed $read ${if (read == 1) "novel" else "novels"}",
            if (new > 0) "$new with a new chapter" else null,
            if (failed > 0) "$failed couldn't be read" else null,
        ).joinToString(" · ")
    }

    /** Refreshes [novel] and says whether any of its pages could be read. */
    private fun refresh(novel: OfflineNovel): Boolean {
        // A chapter that led on goes on doing so, so its page isn't loaded again.
        val known = novel.pageUrl != null && novel.ledOnUrl != null && novel.ledOnUrl == lastOf(novel.id)?.url
        val checked = !known && hasNext(novel.id) != null
        return readDetails(novel.id) || checked
    }

    /** Runs [readDetails] by itself, as nobody waits for it: it shows on the shelf once it is there. */
    fun fetchDetails(id: Long) {
        thread(name = "novel-details") {
            runCatching { readDetails(id) }.onFailure { SessionLog.log("Novel details failed: ${it.javaClass.simpleName}", it) }
        }
    }

    /** Reads the cover, the status and the summary of novel [id] from its own page, and says whether that could be read. What the page doesn't say stays as it was. */
    internal fun readDetails(id: Long, now: Long = System.currentTimeMillis()): Boolean {
        val novel = dao.novel(id) ?: return false
        val address = novel.pageUrl ?: novel.indexUrl.takeUnless { dao.isFollowed(novel) } ?: return false
        val page = load(address)
        // A page that is gone often leads to the site's front page.
        if (problemOf(page, address) != null || runCatching { URI(page.url).path }.getOrNull().orEmpty().trim('/').isEmpty()) return false
        val details = novelPage(page.html, page.url)
        details.status?.let { dao.setSiteStatus(id, it.name) }
        details.summary?.let { dao.setSummary(id, it) }
        val saved = saveCover(id, details.covers)
        if (saved) dao.setCover(id, now)
        SessionLog.log("Novel details: ${if (saved) "a cover" else "no cover"}, ${details.status?.name ?: "no status"}, ${if (details.summary != null) "a summary" else "no summary"}")
        return true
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

/** How many pages of one chapter a check for a new one goes through. */
private const val MAX_PARTS = 10
