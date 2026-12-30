package com.arvqa.novelreader.novels

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arvqa.novelreader.browser.BrowseMode
import com.arvqa.novelreader.data.ChapterState
import com.arvqa.novelreader.data.Discovery
import com.arvqa.novelreader.data.DownloadIntent
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.OfflineDao
import com.arvqa.novelreader.data.OfflineNovel
import com.arvqa.novelreader.data.isFollowed
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.data.webNovelStart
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

/** What came of changing a novel's address. */
sealed interface Readdressed {
    /** The novel has its new address. [note] says what became of its chapters, and [moves] has their new addresses by the old. */
    data class Done(val note: String, val moves: Map<String, String> = emptyMap()) : Readdressed

    data class Failed(val reason: String) : Readdressed
}

/** The novel being refreshed, counted from 1, out of [total]. */
class RefreshProgress(val at: Int, val total: Int)

/** A chapter of a shelved [novel] and its [number] in the list, counted from 1, or 0 for a place the reader set on an unlisted page. */
class Listed(val novel: OfflineNovel, val number: Int, val title: String?)

/**
 * The novels on the Web Novels shelf, in the tables of the offline library: each is the list of
 * the chapters opened or downloaded so far, and where the reader stopped. [load] renders a page out of
 * sight, [saveCover] keeps the first picture of a list of addresses, from its page, that can be a novel's cover, and [transaction] runs database work as one step.
 * [moving] runs the work that gives chapters new addresses, by their old ones, and moves their saved text along. Everything here reads the database
 * or the network on the calling thread, so call it off the main thread.
 */
class Shelf(
    private val dao: OfflineDao,
    private val load: (String) -> Page,
    private val saveCover: (id: Long, addresses: List<String>, page: String) -> Boolean = { _, _, _ -> false },
    private val moving: (moves: Map<String, String>, change: () -> Unit) -> Unit = { _, change -> change() },
    private val transaction: (() -> Unit) -> Unit,
) {

    /** The novel being checked for a new chapter, or null. */
    var refreshing by mutableStateOf<Long?>(null)
        private set

    /**
     * Adds the novel of the chapter at [address], which becomes the reader's place. Its list is
     * that chapter and the ones of the novel opened before; [grow] and downloads add to it.
     * On WebNovel [address] can be the novel's own page too, which adds its first chapter.
     * [page] is the page at [address] when it is open already. A novel on the shelf already is not added twice.
     */
    fun add(address: String, page: Page? = null, now: Long = System.currentTimeMillis()): Added {
        val key = normalizeUrl(address)
        (dao.novelAt(key) ?: dao.novelWith(key))?.takeIf { dao.chapterUrls(it.id).isNotEmpty() }?.let { return shelve(it, key) }

        val first = page ?: load(address)
        problemOf(first, first.url)?.let { return Added.Failed(problemText(it)) }
        webNovelStart(first.html, first.url)?.let { start ->
            // The novel's own page says nothing of where the reader is, so it doesn't change their place.
            novelOf(start, PageKind.Chapter("", "", null, null), null)?.let { return Added.Novel(it.id, already = true) }
            return add(start, now = now)
        }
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
            else part != null && (novelPart(first) == part || novel.placeUrl?.let(::novelPart) == part) || novel.placeUrl?.let { at -> isContinuation(at, key) { false } } == true
        }
    }

    /**
     * Gives novel [id] the new [address], of its own page or one of its chapters. When its chapters are there under
     * the same names, as on a site that moved, they all move. On another site only the chapter at [address], which
     * becomes the reader's place, joins the list, in place of the one with its number. The others keep their address.
     */
    fun changeAddress(id: Long, address: String, now: Long = System.currentTimeMillis()): Readdressed {
        val novel = dao.novel(id) ?: return Readdressed.Failed("The novel isn't on your shelf any more.")
        val chapters = dao.chaptersOf(id)
        if (novel.intent == DownloadIntent.Running || chapters.any { it.state == ChapterState.Downloading || it.state == ChapterState.Validating }) {
            return Readdressed.Failed("This novel is downloading. Pause it or let it finish first.")
        }
        val page = load(address)
        problemOf(page, page.url)?.let { return Readdressed.Failed("The page couldn't be read: ${errorText(it)}.") }
        val key = normalizeUrl(page.url)
        val kind = pageKind(page.html, page.url) as? PageKind.Chapter
        val other = dao.novelWith(key)?.takeIf { it.id != id } ?: dao.novelAt(key)?.takeIf { it.id != id } ?: dao.chapter(key)?.takeIf { it.novelId != id }?.let { dao.novel(it.novelId) }
        if (other != null) return Readdressed.Failed("That is the address of ${other.title ?: "another novel"}, which the app has already.")

        val listed = chapters.filter { it.discovery == Discovery.Discovered }.sortedBy { it.listOrder }
        val sample = listed.find { it.url == novel.placeUrl } ?: listed.firstOrNull()
        if (listed.none { it.url == key } && sample != null) {
            newStart(novel, sample, key, kind)?.let { (from, to) ->
                fun new(url: String?) = url?.let { movedTo(it, from, to) }
                val moves = chapters.mapNotNull { row -> new(row.url)?.takeIf { dao.chapter(it) == null }?.let { row.url to it } }.toMap()
                val index = new(novel.indexUrl)?.takeIf { dao.novelAt(it) == null } ?: moves[sample.url] ?: novel.indexUrl
                val own = if (kind == null) key else kind.novel ?: new(novel.pageUrl)
                move(novel, moves) {
                    dao.setAddress(
                        id, hostOf(key).orEmpty(), index, own, new(novel.placeUrl) ?: novel.placeUrl,
                        novel.endUrl?.let { moves[it] }, novel.ledOnUrl?.let { moves[it] },
                    )
                }
                return Readdressed.Done("Address changed. Your place and the chapters moved with it.", moves)
            }
        }
        if (kind == null) {
            if (hostOf(key) != novel.siteDomain) return Readdressed.Failed("The novel's chapters weren't found there. Give the address of the chapter you want to go on from.")
            dao.setPage(id, key)
            return Readdressed.Done("Address changed")
        }
        if (listed.any { it.url == key }) {
            kind.novel?.let { dao.setPage(id, it) }
            return Readdressed.Done("The novel has that chapter already")
        }
        val number = numberIn(kind.name, key)
        val same = listed.find { number != null && numberIn(it.title, it.url) == number }.takeIf { dao.chapter(key) == null }
        val moves = if (same != null) mapOf(same.url to key) else emptyMap()
        move(novel, moves) {
            if (same == null) dao.listChapter(id, key, kind.name, kind.prev, kind.next)
            dao.setAddress(id, hostOf(key).orEmpty(), key, kind.novel, if (same != null && novel.placeUrl == same.url) key else novel.placeUrl, null, null)
            if (dao.novel(id)?.placeUrl != key) dao.setPlace(id, key, kind.name, BrowseMode.Normal.name, null, 0f, now)
        }
        return Readdressed.Done("Address changed. You go on from this chapter, and the other chapters keep their old address.", moves)
    }

    /**
     * What the addresses of [novel]'s chapters start with, and what they start with now that [key], which is a
     * chapter when it has a [kind], is an address of it. Null unless [sample], one of them, is found there.
     */
    private fun newStart(novel: OfflineNovel, sample: OfflineChapter, key: String, kind: PageKind.Chapter?): Pair<String, String>? {
        fun host(url: String) = url.substringAfter("://").substringBefore('/') + "/"
        fun folder(url: String) = url.substringAfter("://").removeSuffix("/") + "/"
        val named = if (kind != null) novelPart(sample.url) to novelPart(key) else novel.pageUrl?.let(::folder) to folder(key)
        for ((from, to) in listOf(named, host(sample.url) to host(key))) {
            if (from == null || to == null || from == to) continue
            val there = movedTo(sample.url, from, to) ?: continue
            if (there == key) return from to to
            // The same site can have another novel under the old name.
            if (kind != null && novelPart(there) != novelPart(key)) continue
            val page = load(there)
            if (problemOf(page, there) != null) continue
            val found = pageKind(page.html, page.url) as? PageKind.Chapter ?: continue
            if (numberIn(found.name, page.url) != numberIn(sample.title, sample.url)) continue
            if (kind == null && from == host(sample.url) && found.novel != key && novel.pageUrl?.let { movedTo(it, from, to) } != key) continue
            return from to to
        }
        return null
    }

    /** Gives the chapters of [novel] in [moves] their new addresses, with all the app keeps by them, along with [change]. */
    private fun move(novel: OfflineNovel, moves: Map<String, String>, change: () -> Unit) = moving(moves) {
        transaction {
            for ((from, to) in moves) {
                dao.moveChapter(from, to)
                dao.moveProgress(from, to, hostOf(to).orEmpty())
                dao.moveHighlights(from, to)
                dao.moveBookmark(from, to)
                dao.moveHistory(from, to)
                dao.moveFinished(from, to)
            }
            change()
            val index = dao.novel(novel.id)?.indexUrl
            if (index != null && index != novel.indexUrl) {
                dao.moveSessions(novel.indexUrl, index)
                dao.moveFinishedOf(novel.indexUrl, index)
            }
        }
        SessionLog.log("Change a novel's address: ${moves.size} chapters moved")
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
        val saved = saveCover(id, details.covers, page.url)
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

/** [url], normalized, with its start [from] changed to [to], neither with "https://", or null when it starts otherwise. */
private fun movedTo(url: String, from: String, to: String): String? {
    val address = url.substringAfter("://")
    return when {
        address.startsWith(from) -> "https://$to${address.removePrefix(from)}"
        address == from.removeSuffix("/") -> "https://${to.removeSuffix("/")}"
        else -> null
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
