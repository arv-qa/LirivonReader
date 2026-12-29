package com.arvqa.novelreader.backup

import com.arvqa.novelreader.browser.BrowseMode
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.data.Bookmark
import com.arvqa.novelreader.data.ChapterProgress
import com.arvqa.novelreader.data.Discovery
import com.arvqa.novelreader.data.Finished
import com.arvqa.novelreader.data.Highlight
import com.arvqa.novelreader.data.HistoryEntry
import com.arvqa.novelreader.data.NovelStatus
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.OfflineDao
import com.arvqa.novelreader.data.OfflineNovel
import com.arvqa.novelreader.data.ReadingSession
import com.arvqa.novelreader.data.isWebUrl
import com.arvqa.novelreader.novels.adoptProgress
import com.arvqa.novelreader.offline.listChapters
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.stats.ReadingKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Bumped when the file's layout changes, so an older app can refuse a newer file. */
const val BACKUP_FORMAT = 4

/**
 * Reading progress, the novels on the shelf with their chapter lists, bookmarks,
 * history, highlights, novel statuses, books (without their files), reading stats
 * and settings as one JSON document. Settings are read on the main thread, so call this from there; the rest is done off it.
 */
suspend fun exportBackup(database: AppDatabase, settings: Settings, incognito: Boolean = false): String {
    val saved = settings.toJson()
    return withContext(Dispatchers.Default) {
        JSONObject()
            .put("format", BACKUP_FORMAT)
            .put("exported_at", System.currentTimeMillis())
            .put("incognito", incognito)
            .put("settings", saved)
            .put("chapter_progress", JSONArray(database.chapterProgress().all().map { it.toJson() }))
            .put("bookmarks", JSONArray(database.bookmarks().all().first().map { it.toJson() }))
            .put("history", JSONArray(database.history().all().first().map { it.toJson() }))
            .put("highlights", JSONArray(database.highlights().all().map { it.toJson() }))
            .put("novel_statuses", JSONArray(database.novelStatuses().all().first().map { it.toJson() }))
            .put("novels", JSONArray(savedNovels(database.offline())))
            .put("books", JSONArray(savedBooks(database.books(), database.bookShelf()).map { it.toJson() }))
            .put("reading_sessions", JSONArray(database.stats().sessions().first().map { it.toJson() }))
            .put("finished", JSONArray(database.stats().finished().first().map { it.toJson() }))
            .toString()
    }
}

/**
 * Merges a backup into the app: a chapter, bookmark, history page or novel status already here keeps
 * whichever copy is newer, a highlight is added unless the same one is here,
 * a reading session here keeps whichever copy is longer, novels merge as [mergeNovel] says and books as [mergeBook] says. Throws [IllegalArgumentException] for a file this app can't read,
 * and for a backup of incognito mode anywhere but in [incognito] mode.
 */
suspend fun importBackup(database: AppDatabase, settings: Settings, text: String, incognito: Boolean = false) {
    val json = runCatching { JSONObject(text) }.getOrNull()?.takeIf { it.has("format") }
        ?: throw IllegalArgumentException("This isn't a Lirivon backup")
    require(json.getInt("format") <= BACKUP_FORMAT) { "This backup is from a newer Lirivon. Update the app first." }
    require(incognito || !json.optBoolean("incognito")) { "This is a backup of incognito mode. Restore it there." }

    val progressDao = database.chapterProgress()
    val progressNow = progressDao.all().associate { it.chapterUrl to it.updatedAt }
    json.optJSONArray("chapter_progress").objects().map(::progressFrom)
        .filter { isWebUrl(it.chapterUrl) && isNewer(progressNow[it.chapterUrl], it.updatedAt) }
        .forEach { progressDao.save(it) }

    val bookmarkDao = database.bookmarks()
    val bookmarksNow = bookmarkDao.all().first().associate { it.key to it.createdAt }
    json.optJSONArray("bookmarks").objects().map(::bookmarkFrom)
        .filter { isWebUrl(it.url) && isNewer(bookmarksNow[it.key], it.createdAt) }
        .forEach { bookmarkDao.save(it) }

    val historyDao = database.history()
    val historyNow = historyDao.all().first().associate { it.url to it.visitedAt }
    historyDao.recordAll(
        json.optJSONArray("history").objects().map(::historyFrom)
            .filter { isWebUrl(it.url) && isNewer(historyNow[it.url], it.visitedAt) }
            .sortedBy { it.visitedAt },
    )

    val highlightDao = database.highlights()
    val highlightsNow = highlightDao.all().map { it.copy(id = 0, color = 0, createdAt = 0) }.toSet()
    json.optJSONArray("highlights").objects().map(::highlightFrom)
        .filter { it.copy(color = 0, createdAt = 0) !in highlightsNow }
        .forEach { highlightDao.insert(it) }

    val statusDao = database.novelStatuses()
    val statusesNow = statusDao.all().first().associate { (it.siteDomain to it.novelTitle) to it.updatedAt }
    json.optJSONArray("novel_statuses").objects().map(::statusFrom)
        .filter { isNewer(statusesNow[it.siteDomain to it.novelTitle], it.updatedAt) }
        .forEach { statusDao.save(it) }

    withContext(Dispatchers.IO) {
        json.optJSONArray("novels").objects().map { novelFrom(it) to chaptersFrom(it) }.filter { (novel, _) -> isWebUrl(novel.indexUrl) }
            .forEach { (novel, chapters) -> mergeNovel(database.offline(), novel, chapters) }
        database.offline().adoptProgress()
    }

    json.optJSONArray("books").objects().mapNotNull(::savedBookFrom)
        .forEach { mergeBook(database.books(), database.bookShelf(), it) }

    val stats = database.stats()
    val sessionsNow = stats.sessions().first().associate { it.startedAt to it.totalMs }
    json.optJSONArray("reading_sessions").objects().map(::sessionFrom)
        // The backup may have been made while the session here went on.
        .filter { isNewer(sessionsNow[it.startedAt], it.totalMs) }
        .forEach { stats.save(it) }
    json.optJSONArray("finished").objects().map(::finishedFrom).forEach { stats.finish(it) }

    json.optJSONObject("settings")?.let(settings::restore)
}

/** Whether a backup's row should replace the one here, last changed at [here] (null when there is none). */
internal fun isNewer(here: Long?, backup: Long): Boolean = here == null || backup > here

/** The novels on the shelf with their chapter lists. */
internal fun savedNovels(dao: OfflineDao): List<JSONObject> = dao.shelved().map { novel ->
    val chapters = dao.chaptersOf(novel.id).filter { it.discovery == Discovery.Discovered }.sortedBy { it.listOrder }
    novel.toJson().put("chapters", JSONArray(chapters.map { JSONObject().put("url", it.url).put("title", it.title.orEmpty()) }))
}

internal fun chaptersFrom(json: JSONObject): List<OfflineChapter> =
    json.optJSONArray("chapters").objects().filter { isWebUrl(it.getString("url")) }
        .mapIndexed { i, it -> OfflineChapter(novelId = 0, url = it.getString("url"), listOrder = i, title = it.getString("title")) }

/** Puts a backup's novel on the shelf, with its [chapters]. One here already takes the chapters it lacks, the backup's place in it when that is newer, and its status when it has none. */
internal fun mergeNovel(dao: OfflineDao, saved: OfflineNovel, chapters: List<OfflineChapter> = emptyList()) {
    val here = dao.novelAt(saved.indexUrl) ?: (listOf(saved.indexUrl) + chapters.map { it.url }).firstNotNullOfOrNull(dao::chapter)?.let { dao.novel(it.novelId) }
    if (here == null) {
        val id = dao.insertNovel(saved)
        dao.insertChapters(chapters.map { it.copy(novelId = id) })
        return
    }
    dao.shelve(here.id)
    dao.listChapters(here.id, chapters.map { it.url to it.title.orEmpty() })
    val url = saved.placeUrl
    if (url != null && isWebUrl(url) && isNewer(here.readAt, saved.readAt ?: 0)) {
        dao.setPlace(here.id, url, saved.placeTitle, saved.placeMode ?: BrowseMode.Normal.name, saved.placeText, saved.placePercent, saved.readAt ?: 0)
    }
    if (here.status == null) saved.status?.let { dao.setStatus(here.id, it) }
}

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

internal fun JSONObject.optStringOrNull(name: String): String? = if (isNull(name)) null else getString(name)

private fun ChapterProgress.toJson() = JSONObject()
    .put("chapter_url", chapterUrl)
    .put("site_domain", siteDomain)
    .put("novel_title", novelTitle)
    .put("chapter_title", chapterTitle)
    .put("paragraph_index", paragraphIndex)
    .put("percent", percent.toDouble())
    .put("updated_at", updatedAt)

private fun progressFrom(json: JSONObject) = ChapterProgress(
    chapterUrl = json.getString("chapter_url"),
    siteDomain = json.getString("site_domain"),
    novelTitle = json.optStringOrNull("novel_title"),
    chapterTitle = json.optStringOrNull("chapter_title"),
    paragraphIndex = json.getInt("paragraph_index"),
    percent = json.getDouble("percent").toFloat(),
    updatedAt = json.getLong("updated_at"),
)

private fun Bookmark.toJson() = JSONObject()
    .put("url_key", key)
    .put("url", url)
    .put("title", title)
    .put("created_at", createdAt)

private fun bookmarkFrom(json: JSONObject) = Bookmark(
    key = json.getString("url_key"),
    url = json.getString("url"),
    title = json.optStringOrNull("title"),
    createdAt = json.getLong("created_at"),
)

private fun HistoryEntry.toJson() = JSONObject()
    .put("url", url)
    .put("title", title)
    .put("visited_at", visitedAt)
    .put("mode", mode)

private fun historyFrom(json: JSONObject) = HistoryEntry(
    url = json.getString("url"),
    title = json.optStringOrNull("title"),
    visitedAt = json.getLong("visited_at"),
    mode = json.getString("mode"),
)

private fun Highlight.toJson() = JSONObject()
    .put("chapter_url", chapterUrl)
    .put("block", block)
    .put("start", start)
    .put("end", end)
    .put("text", text)
    .put("color", color)
    .put("created_at", createdAt)

private fun highlightFrom(json: JSONObject) = Highlight(
    chapterUrl = json.getString("chapter_url"),
    block = json.getInt("block"),
    start = json.getInt("start"),
    end = json.getInt("end"),
    text = json.getString("text"),
    color = json.getInt("color"),
    createdAt = json.getLong("created_at"),
)

private fun NovelStatus.toJson() = JSONObject()
    .put("site_domain", siteDomain)
    .put("novel_title", novelTitle)
    .put("status", status)
    .put("updated_at", updatedAt)

private fun statusFrom(json: JSONObject) = NovelStatus(
    siteDomain = json.getString("site_domain"),
    novelTitle = json.getString("novel_title"),
    status = json.getString("status"),
    updatedAt = json.getLong("updated_at"),
)

internal fun ReadingSession.toJson() = JSONObject()
    .put("started_at", startedAt)
    .put("ended_at", endedAt)
    .put("day", day)
    .put("kind", kind.name)
    .put("item", item)
    .put("title", title)
    .put("read_ms", readMs)
    .put("listened_ms", listenedMs)
    .put("amount", amount)

internal fun sessionFrom(json: JSONObject) = ReadingSession(
    startedAt = json.getLong("started_at"),
    endedAt = json.getLong("ended_at"),
    day = json.getLong("day"),
    kind = ReadingKind.valueOf(json.getString("kind")),
    item = json.getString("item"),
    title = json.getString("title"),
    readMs = json.getLong("read_ms"),
    listenedMs = json.getLong("listened_ms"),
    amount = json.getInt("amount"),
)

internal fun Finished.toJson() = JSONObject()
    .put("part", part)
    .put("kind", kind.name)
    .put("item", item)
    .put("whole", whole)
    .put("day", day)
    .put("finished_at", finishedAt)

internal fun finishedFrom(json: JSONObject) = Finished(
    part = json.getString("part"),
    kind = ReadingKind.valueOf(json.getString("kind")),
    item = json.getString("item"),
    whole = json.getBoolean("whole"),
    day = json.getLong("day"),
    finishedAt = json.getLong("finished_at"),
)

internal fun OfflineNovel.toJson() = JSONObject()
    .put("index_url", indexUrl)
    .put("title", title)
    .put("site_domain", siteDomain)
    .put("status", status)
    .put("place_url", placeUrl)
    .put("place_title", placeTitle)
    .put("place_mode", placeMode)
    .put("place_text", placeText)
    .put("place_percent", placePercent.toDouble())
    .put("read_at", readAt)
    .put("page_url", pageUrl)
    .put("site_status", siteStatus)
    .put("summary", summary)
    .put("updated_at", updatedAt)

internal fun novelFrom(json: JSONObject) = OfflineNovel(
    title = json.optStringOrNull("title"),
    siteDomain = json.getString("site_domain"),
    indexUrl = json.getString("index_url"),
    updatedAt = json.getLong("updated_at"),
    onShelf = true,
    status = json.optStringOrNull("status"),
    placeUrl = json.optStringOrNull("place_url")?.takeIf(::isWebUrl),
    placeTitle = json.optStringOrNull("place_title"),
    placeMode = json.optStringOrNull("place_mode"),
    placeText = json.optStringOrNull("place_text"),
    placePercent = json.optDouble("place_percent", 0.0).toFloat(),
    readAt = if (json.isNull("read_at")) null else json.getLong("read_at"),
    pageUrl = json.optStringOrNull("page_url")?.takeIf(::isWebUrl),
    siteStatus = json.optStringOrNull("site_status"),
    summary = json.optStringOrNull("summary"),
)
