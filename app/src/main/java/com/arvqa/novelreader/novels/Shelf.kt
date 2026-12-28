package com.arvqa.novelreader.novels

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arvqa.novelreader.books.linkIn
import com.arvqa.novelreader.browser.BrowseMode
import com.arvqa.novelreader.data.Discovery
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.OfflineDao
import com.arvqa.novelreader.data.OfflineNovel
import com.arvqa.novelreader.data.isFollowed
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
import com.arvqa.novelreader.offline.isContinuation
import com.arvqa.novelreader.offline.mayFollow
import com.arvqa.novelreader.offline.mergeChapters
import com.arvqa.novelreader.offline.problemOf
import com.arvqa.novelreader.offline.sameNovel

/** What came of adding a novel. */
sealed interface Added {
    /**
     * The novel is on the shelf; [already] says it was before. [placed] is false when the chapter it was added from
     * isn't in its list. [followed] says that no list was found, so it grows from that chapter instead.
     */
    data class Novel(val id: Long, val already: Boolean, val placed: Boolean, val followed: Boolean = false) : Added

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
     * When no list can be found from a chapter, that chapter starts one, which [grow] and downloads add to.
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
            index = kind.index ?: return follow(first.url, kind, now)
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
        // An address that isn't the index after all. Other problems may pass, or need the reader.
        val noIndex = kind is PageKind.Chapter && (found.problem == ChapterError.NotFound || found.problem == ChapterError.OffSite)
        if (!noIndex) found.problem?.let { return Added.Failed(problemText(it)) }
        val onSite = found.chapters.filter { !it.offSite }
        SessionLog.log("Add a novel: ${onSite.size} chapters on ${found.pages} pages, stopped by ${found.stop}")
        if (onSite.isEmpty()) {
            return if (kind is PageKind.Chapter) follow(first.url, kind, now)
            else Added.Failed(
                "No chapter list was found on this page. Use the address of the page that lists the novel's chapters, " +
                    "or of its first chapter to build the list from there.",
            )
        }
        // The same novel by another address: its chapters are listed already.
        val owners = onSite.mapNotNull { dao.chapter(it.url)?.novelId }
        val owner = owners.groupingBy { it }.eachCount().maxByOrNull { it.value }?.takeIf { it.value * 2 > onSite.size }?.key
        // A novel whose list was built from its chapters now gets its index.
        val followed = if (owner != null || dao.novelAt(index) != null) null else owners.distinct().firstOrNull { id -> dao.novel(id)?.let(dao::isFollowed) == true }
        var id = 0L
        transaction {
            (owner?.takeIf { dao.novelAt(index) == null && dao.novel(it)?.let(dao::isFollowed) == true } ?: followed)?.let { dao.setIndex(it, index) }
            id = owner ?: followed ?: dao.novelAt(index)?.id
                ?: dao.insertNovel(OfflineNovel(title = title?.ifBlank { null }, siteDomain = hostOf(index).orEmpty(), indexUrl = index, updatedAt = now))
            merge(id, mergeChapters(id, dao.chaptersOf(id), found.chapters))
        }
        return shelve(checkNotNull(dao.novel(id)), place)
    }

    /** Puts the novel of the chapter [page] at [url] on the shelf with that chapter as its whole list so far. */
    private fun follow(url: String, page: PageKind.Chapter, now: Long): Added {
        val key = normalizeUrl(url)
        // The chapter may be listed by a novel that isn't on the shelf.
        var id = dao.chapter(key)?.novelId ?: 0L
        if (id == 0L) {
            transaction {
                id = dao.novelAt(key)?.id
                    ?: dao.insertNovel(OfflineNovel(title = page.title.ifBlank { null }, siteDomain = hostOf(key).orEmpty(), indexUrl = key, updatedAt = now))
                dao.insertChapters(listOf(OfflineChapter(novelId = id, url = key, listOrder = 0, title = page.name)))
            }
        }
        SessionLog.log("Add a novel: no chapter list found, so it starts from this chapter")
        val novel = checkNotNull(dao.novel(id))
        return (shelve(novel, key) as Added.Novel).copy(followed = dao.isFollowed(novel))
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

    /**
     * Adds the chapter [page] at [url], open in the reader, to the list whose end it comes right after or
     * whose start it comes right before. [reading] is the novel being read. With [onlyFollowed],
     * a novel that has an index is left alone. Returns whether it did.
     */
    fun grow(url: String, page: PageKind.Chapter, reading: Long?, onlyFollowed: Boolean = false): Boolean {
        val key = normalizeUrl(url)
        val id = page.near.firstNotNullOfOrNull(dao::chapter)?.novelId ?: reading ?: return false
        val novel = dao.novel(id)?.takeIf { it.onShelf } ?: return false
        if (dao.chapter(key) != null || onlyFollowed && !dao.isFollowed(novel)) return false
        val rows = listed(id)
        val first = rows.firstOrNull() ?: return false
        val last = rows.last()
        // Previous can lead to the last page of a chapter split over pages.
        val after = page.prev != null && (page.prev == last.url || isContinuation(last.url, page.prev) { false })
        val beside = if (after) last else if (page.next == first.url) first else return false
        if (isContinuation(beside.url, key) { false } || !mayFollow(beside.url, key) || !sameNovel(key, page.name, beside.title)) return false
        dao.insertChapters(listOf(OfflineChapter(novelId = id, url = key, listOrder = beside.listOrder + if (after) 1 else -1, title = page.name)))
        return true
    }

    /** Whether the chapter at [url] is the first or the last of its novel's list. */
    fun atEnd(url: String): Boolean {
        val row = dao.chapter(normalizeUrl(url)) ?: return false
        return dao.previous(row.novelId, row.listOrder) == null || dao.next(row.novelId, row.listOrder) == null
    }

    private fun listed(id: Long) = dao.chaptersOf(id).filter { it.discovery == Discovery.Discovered }.sortedBy { it.listOrder }

    /**
     * Follows Next from the novel's last chapter, for at most [MAX_NEW_CHAPTERS] chapters the list
     * lacks. Returns how many it added, or null when the last chapter couldn't be read.
     */
    private fun followNext(id: Long): Int? {
        var end = listed(id).lastOrNull() ?: return null
        var page = load(end.url)
        if (problemOf(page, end.url) != null) return null
        var kind = pageKind(page.html, page.url) as? PageKind.Chapter ?: return null
        var added = 0
        val visited = hashSetOf(end.url)
        while (added < MAX_NEW_CHAPTERS && visited.size < MAX_FOLLOWED_PAGES) {
            val next = kind.next ?: break
            if (dao.chapter(next) != null || !visited.add(next)) break
            val part = isContinuation(end.url, next) { false }
            if (!part && !mayFollow(end.url, next)) break
            page = load(next)
            if (problemOf(page, next) != null) break
            kind = pageKind(page.html, page.url) as? PageKind.Chapter ?: break
            if (part) continue
            if (dao.chapter(normalizeUrl(page.url)) != null || !sameNovel(next, kind.name, end.title)) break
            dao.insertChapters(listOf(OfflineChapter(novelId = id, url = next, listOrder = end.listOrder + 1, title = kind.name)))
            end = dao.chapter(next) ?: break
            added++
        }
        return added
    }

    /** Reads the novel's chapter list again, or without an index follows Next from its last chapter. Returns how many chapters are new, or null when the list couldn't be read. */
    fun refresh(id: Long): Int? {
        val novel = dao.novel(id) ?: return null
        refreshing = id
        try {
            if (dao.isFollowed(novel)) return followNext(id).also { SessionLog.log("Check for new chapters: ${it ?: "none could be read"} by following Next") }
            val found = discover(novel.indexUrl, load)
            if (found.problem != null || found.chapters.none { !it.offSite }) return null
            var added = 0
            transaction {
                val before = dao.chaptersOf(id)
                val rows = mergeChapters(id, before, found.chapters)
                added = rows.count { it.id == 0L }
                merge(id, rows)
            }
            // The list goes on past the index, so the index lacks chapters.
            if (listed(id).lastOrNull()?.url !in found.chapters.map { it.url }) added += followNext(id) ?: 0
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

/** How many chapters one check for new ones adds by following Next, which loads each of them. */
internal const val MAX_NEW_CHAPTERS = 10
private const val MAX_FOLLOWED_PAGES = 20

/** How many chapters of a page's list are enough to tell whose they are. */
private const val SAMPLE = 40

/** An address typed or pasted as a novel's index, or null when it isn't one. */
internal fun indexAddress(text: String): String? = linkIn(text)?.takeIf(::isWebUrl)
