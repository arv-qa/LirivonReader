package com.arvqa.novelreader.offline

import com.arvqa.novelreader.data.ChapterState
import com.arvqa.novelreader.data.Discovery
import com.arvqa.novelreader.data.DownloadIntent
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.OfflineDao
import com.arvqa.novelreader.data.isFollowed
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.feedback.SessionLog
import java.io.IOException

/** Why a download stopped by itself. The reader puts it right, then resumes. */
enum class PauseReason { SignIn, Captcha, Forbidden, RateLimited, Network, Storage, Failures, TimeLimit, Wifi }

const val MAX_ATTEMPTS = 3
const val MIN_FREE_BYTES = 200L * 1024 * 1024
private const val MAX_FAILURES_IN_A_ROW = 5
private const val BACKOFF_MILLIS = 5_000L
private const val MAX_WAIT_MILLIS = 10 * 60 * 1000L
private const val PACE_MILLIS = 2_000L

/** [load], one page at a time, with at least two seconds between the end of one load and the start of the next. */
class PacedLoader(
    private val load: (String) -> Page,
    private val sleep: (Long) -> Unit = Thread::sleep,
    private val now: () -> Long = System::currentTimeMillis,
) : (String) -> Page {
    private var last: Long? = null

    @Synchronized
    override fun invoke(url: String): Page {
        last?.let { sleep((it + PACE_MILLIS - now()).coerceIn(0, PACE_MILLIS)) }
        return load(url).also { last = now() }
    }
}

/**
 * Downloads a novel's Pending chapters one at a time, in the list's order. Every change
 * of a chapter's state is saved as it happens, so the app can stop at any point and
 * [ChapterFiles.reconcile] then [run] carry on with nothing lost, skipped or done twice.
 * [freeBytes] is the phone's free storage, and [wifiNeeded] is true while the reader wants
 * Wi-Fi only and the phone is on another connection.
 *
 * Once nothing is Pending and the last listed chapter is saved, Next links are followed to
 * chapters the list lacks: through its gaps, on to the novel's end, and then the first one's Previous to its start.
 * Such a chapter is a row without a title until it is saved, and is taken out when it isn't one.
 */
class Downloader(
    private val dao: OfflineDao,
    private val files: ChapterFiles,
    private val fetcher: ChapterFetcher,
    private val freeBytes: () -> Long,
    private val sleep: (Long) -> Unit = Thread::sleep,
    private val now: () -> Long = System::currentTimeMillis,
    private val wifiNeeded: () -> Boolean = { false },
) {
    /**
     * Runs until novel [id] has no Pending chapter, the reader pauses or cancels it, or
     * something only the reader can put right stops it. A failure that may pass is tried
     * [MAX_ATTEMPTS] times, waiting longer each time and as long as the site asks.
     */
    fun run(id: Long) {
        val listed = dao.chapterUrls(id).toHashSet()
        val followed = HashSet<String>()
        var failures = 0
        while (dao.novel(id)?.intent == DownloadIntent.Running) {
            val chapter = dao.nextPending(id) ?: further(id, followed)?.also { listed += it.url } ?: return dao.setIntent(id, DownloadIntent.None, null, now())
            if (freeBytes() < MIN_FREE_BYTES) return pause(id, PauseReason.Storage)
            if (wifiNeeded()) return pause(id, PauseReason.Wifi)
            if (chapter.attempts >= MAX_ATTEMPTS) {
                // Tried this often already, counting tries the app was stopped in.
                dao.updateChapter(chapter.copy(state = ChapterState.Failed, error = chapter.error ?: ChapterError.Network.name))
                continue
            }
            val trying = chapter.copy(state = ChapterState.Downloading, attempts = chapter.attempts + 1)
            dao.updateChapter(trying)
            when (val fetched = fetcher.fetch(chapter.url, chapter.title) { it in listed }) {
                is Fetched.Ok -> {
                    if (chapter.title == null && !sameNovel(chapter.url, fetched.chapter.chapterTitle, besideOf(chapter))) {
                        dao.deleteChapter(chapter.id)
                        continue
                    }
                    val validating = trying.copy(title = chapter.title ?: listTitle(fetched.chapter.chapterTitle), state = ChapterState.Validating, parts = fetched.parts.joinToString("\n").ifEmpty { null })
                    dao.updateChapter(validating)
                    try {
                        files.save(validating, fetched.chapter, now())
                    } catch (e: IOException) {
                        dao.updateChapter(chapter)
                        return pause(id, PauseReason.Storage)
                    }
                    SessionLog.log("Download: chapter ${chapter.listOrder} saved, try ${trying.attempts}")
                    failures = 0
                }
                is Fetched.Failed -> {
                    val error = fetched.error
                    SessionLog.log("Download: chapter ${chapter.listOrder} failed, $error, try ${trying.attempts}")
                    when {
                        // Needs the reader: leave the chapter as it was and stop.
                        error.pause -> {
                            dao.updateChapter(chapter)
                            return pause(id, PauseReason.valueOf(error.name))
                        }
                        error.retry && trying.attempts < MAX_ATTEMPTS -> {
                            dao.updateChapter(trying.copy(state = ChapterState.Pending, error = error.name))
                            val asked = (fetched.retryAfter ?: 0) * 1000L
                            sleep(maxOf(BACKOFF_MILLIS shl (trying.attempts - 1), asked).coerceAtMost(MAX_WAIT_MILLIS))
                        }
                        // No connection, or the site says slow down: the next chapters would fail the same way.
                        error == ChapterError.Network || error == ChapterError.RateLimited -> {
                            dao.updateChapter(chapter.copy(attempts = 0))
                            return pause(id, PauseReason.valueOf(error.name))
                        }
                        // Next or Previous led to something that isn't a chapter.
                        chapter.title == null && error != ChapterError.Server -> dao.deleteChapter(chapter.id)
                        else -> {
                            dao.updateChapter(trying.copy(state = ChapterState.Failed, error = error.name))
                            if (++failures == MAX_FAILURES_IN_A_ROW) return pause(id, PauseReason.Failures)
                        }
                    }
                }
            }
        }
    }

    /**
     * Lists the chapter that Next leads to at a gap or the end of the list, or else the first
     * one's Previous, unless it was [followed] before.
     */
    private fun further(id: Long, followed: MutableSet<String>): OfflineChapter? {
        val listed = dao.chaptersOf(id).filter { it.discovery == Discovery.Discovered }.sortedBy { it.listOrder }
        val last = listed.lastOrNull()?.takeIf { it.state == ChapterState.Verified } ?: return null
        if (dao.novel(id)?.let(dao::isFollowed) == true) {
            listed.zipWithNext().filter { (a, b) -> a.state == ChapterState.Verified && isGap(a, b) }
                .forEach { (a, _) -> lead(a, 1, followed)?.let { return it } }
        }
        return lead(last, 1, followed) ?: listed.first().takeIf { it.state == ChapterState.Verified }?.let { lead(it, -1, followed) }
    }

    /** Lists the chapter that Next leads to from [chapter], or Previous when [step] is -1. */
    private fun lead(chapter: OfflineChapter, step: Int, followed: MutableSet<String>): OfflineChapter? {
        val saved = files.open(chapter.url) ?: return null
        val link = (if (step > 0) saved.nextUrl else saved.prevUrl)?.let(::normalizeUrl) ?: return null
        if (!mayFollow(chapter.url, link) || dao.chapter(link) != null || !followed.add(link)) return null
        if (step > 0) dao.makeRoom(chapter.novelId, chapter.listOrder + 1)
        dao.insertChapters(listOf(OfflineChapter(novelId = chapter.novelId, url = link, listOrder = chapter.listOrder + step, title = null, state = ChapterState.Pending)))
        return dao.chapter(link)
    }

    /** The title of the chapter that [chapter] was found from. */
    private fun besideOf(chapter: OfflineChapter): String? =
        (dao.previous(chapter.novelId, chapter.listOrder) ?: dao.next(chapter.novelId, chapter.listOrder))?.let(dao::chapter)?.title

    private fun pause(id: Long, reason: PauseReason) {
        SessionLog.log("Download: paused, $reason")
        dao.setIntent(id, DownloadIntent.Paused, reason.name, now())
    }
}
