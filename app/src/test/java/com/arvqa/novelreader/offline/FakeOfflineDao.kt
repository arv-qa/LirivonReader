package com.arvqa.novelreader.offline

import com.arvqa.novelreader.data.ChapterProgress
import com.arvqa.novelreader.data.ChapterState
import com.arvqa.novelreader.data.Discovery
import com.arvqa.novelreader.data.DownloadIntent
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.OfflineDao
import com.arvqa.novelreader.data.OfflineNovel

/** Stands in for the app being stopped at that point. */
class Killed : RuntimeException("stopped")

/** The offline tables in memory. [failNextUpdate] stops the app just before a chapter row is saved. */
class FakeOfflineDao : OfflineDao {
    val novels = LinkedHashMap<Long, OfflineNovel>()
    val rows = LinkedHashMap<Long, OfflineChapter>()
    var failNextUpdate = false

    fun add(novel: OfflineNovel): OfflineNovel = novel.copy(id = novels.size + 1L).also { novels[it.id] = it }

    fun add(chapter: OfflineChapter): OfflineChapter = chapter.copy(id = (rows.keys.maxOrNull() ?: 0) + 1).also { rows[it.id] = it }

    override fun deleteChapter(id: Long) {
        rows.remove(id)
    }

    override fun setIndex(id: Long, indexUrl: String) = change(id) { it.copy(indexUrl = indexUrl) }

    override fun chapters(): List<OfflineChapter> = rows.values.toList()

    override fun chapter(url: String): OfflineChapter? = rows.values.find { it.url == url }

    override fun updateChapter(chapter: OfflineChapter) {
        if (failNextUpdate) {
            failNextUpdate = false
            throw Killed()
        }
        rows[chapter.id] = chapter
    }

    override fun chapterUrls(novelId: Long): List<String> = rows.values.filter { it.novelId == novelId }.map { it.url }

    override fun nextPending(novelId: Long): OfflineChapter? =
        rows.values.filter { it.novelId == novelId && it.state == ChapterState.Pending }.minByOrNull { it.listOrder }

    override fun novel(id: Long): OfflineNovel? = novels[id]

    override fun setIntent(id: Long, intent: DownloadIntent, pauseReason: String?, now: Long) {
        novels[id] = novels.getValue(id).copy(intent = intent, pauseReason = pauseReason, updatedAt = now)
    }

    override fun novelAt(indexUrl: String): OfflineNovel? = novels.values.find { it.indexUrl == indexUrl }
    override fun insertNovel(novel: OfflineNovel): Long = add(novel).id
    override fun chaptersOf(novelId: Long): List<OfflineChapter> = rows.values.filter { it.novelId == novelId }

    override fun insertChapters(chapters: List<OfflineChapter>) = chapters.filter { new -> chapter(new.url) == null }.forEach { add(it) }

    override fun updateChapters(chapters: List<OfflineChapter>) = chapters.forEach { rows[it.id] = it }

    override fun previous(novelId: Long, listOrder: Int): String? =
        listedOf(novelId).filter { it.listOrder < listOrder }.maxByOrNull { it.listOrder }?.url

    override fun next(novelId: Long, listOrder: Int): String? = listedOf(novelId).filter { it.listOrder > listOrder }.minByOrNull { it.listOrder }?.url

    private fun listedOf(novelId: Long) = chaptersOf(novelId).filter { it.discovery == Discovery.Discovered }

    override fun novelWith(url: String): OfflineNovel? {
        val owner = chapter(url)?.takeIf { it.discovery == Discovery.Discovered }?.novelId
        return novels.values.filter { it.onShelf && (it.id == owner || it.placeUrl == url) }.minByOrNull { it.placeUrl == url }
    }

    override fun numberOf(novelId: Long, url: String): Int {
        val here = chapter(url)?.takeIf { it.novelId == novelId } ?: return 0
        return listedOf(novelId).count { it.listOrder <= here.listOrder }
    }

    override fun shelve(id: Long) = change(id) { it.copy(onShelf = true) }
    override fun setTitle(id: Long, title: String) = change(id) { it.copy(title = title) }
    override fun setStatus(id: Long, status: String) = change(id) { it.copy(status = status) }

    override fun setPlace(id: Long, url: String, title: String?, mode: String, text: String?, percent: Float, now: Long) =
        change(id) { it.copy(placeUrl = url, placeTitle = title, placeMode = mode, placeText = text, placePercent = percent, readAt = now) }

    override fun shelved(): List<OfflineNovel> = novels.values.filter { it.onShelf }

    /** The Reader Mode progress and novel statuses, which other tables hold. */
    val progress = ArrayList<ChapterProgress>()
    val statuses = HashMap<Pair<String, String>, String>()

    override fun lastRead(id: Long): ChapterProgress? = progress.filter { chapter(it.chapterUrl)?.novelId == id }.maxByOrNull { it.updatedAt }
    override fun statusOf(siteDomain: String, novelTitle: String): String? = statuses[siteDomain to novelTitle]

    private fun change(id: Long, change: (OfflineNovel) -> OfflineNovel) {
        novels.computeIfPresent(id) { _, novel -> change(novel) }
    }

    // The screens and the app's own glue use these; the tests don't.
    override fun novels() = TODO()
    override fun listed(novelId: Long) = TODO()
    override fun setReport(id: Long, report: String, now: Long) = TODO()
    override fun deleteNovel(id: Long) = TODO()
    override fun runningNovel() = TODO()
    override fun pauseRunning(pauseReason: String?, now: Long) = TODO()
    override fun choose(novelId: Long, from: Int, to: Int) = TODO()
    override fun unchoose(novelId: Long) = TODO()
    override fun retryFailed(novelId: Long) = TODO()
    override fun forgetSaved(novelId: Long) = TODO()
    override fun forgetProgress(novelId: Long) = TODO()
}
