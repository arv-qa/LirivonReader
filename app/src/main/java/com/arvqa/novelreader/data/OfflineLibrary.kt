package com.arvqa.novelreader.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** What the reader last asked of a novel's download. A crash or restart never changes it. */
enum class DownloadIntent { None, Running, Paused, Cancelled }

/** Where a chapter's download stands. Only [Verified] chapters can be read offline. */
enum class ChapterState { Pending, Downloading, Validating, Verified, Failed, Skipped }

/** What the chapter list said about a link, whatever came of loading it. Excluded links are on another site. */
enum class Discovery { Discovered, Excluded }

/** Whether the feasibility check tried a chapter. Passing it is not a download. */
enum class SampleResult { NotTested, Passed, Failed }

/**
 * A novel in the offline library. [indexUrl], normalized with [normalizeUrl], is the chapter it was
 * added from, or, for a novel from before its list was made of the chapters opened, the page that listed
 * them. [report] is its last feasibility report, made at [checkedAt].
 * [pauseReason] says why a download stopped by itself, such as a sign-in page.
 * The Web Novels shelf shows the ones [onShelf]: the rest were only checked for a download.
 * [placeUrl] is the chapter the reader stopped in, normalized too, [placeMode] the
 * [com.arvqa.novelreader.browser.BrowseMode] name it was read in, [placeText] the text that was
 * at the top, or null for the chapter's start, [placePercent] how far through the chapter that is
 * (0 to 1), and [readAt] when. [status] is a [com.arvqa.novelreader.library.ReadingStatus] name.
 * [pageUrl] is the novel's own page on its site, once a chapter has linked to it. From there come [siteStatus],
 * a [com.arvqa.novelreader.novels.SiteStatus] name, the [summary] of what it is about, and the cover, saved at [coverAt] or null when there is none.
 * [endUrl] was the last listed chapter when a check found none after it, and [ledOnUrl] when a check found one. When
 * both are the last chapter still, the one after it is new.
 */
@Entity(tableName = "offline_novel", indices = [Index("index_url", unique = true)])
data class OfflineNovel(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String?,
    @ColumnInfo(name = "site_domain") val siteDomain: String,
    @ColumnInfo(name = "index_url") val indexUrl: String,
    val intent: DownloadIntent = DownloadIntent.None,
    @ColumnInfo(name = "pause_reason") val pauseReason: String? = null,
    val report: String? = null,
    @ColumnInfo(name = "checked_at") val checkedAt: Long? = null,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "on_shelf", defaultValue = "0") val onShelf: Boolean = false,
    val status: String? = null,
    @ColumnInfo(name = "place_url") val placeUrl: String? = null,
    @ColumnInfo(name = "place_title") val placeTitle: String? = null,
    @ColumnInfo(name = "place_mode") val placeMode: String? = null,
    @ColumnInfo(name = "place_text") val placeText: String? = null,
    @ColumnInfo(name = "place_percent", defaultValue = "0") val placePercent: Float = 0f,
    @ColumnInfo(name = "read_at") val readAt: Long? = null,
    @ColumnInfo(name = "page_url") val pageUrl: String? = null,
    @ColumnInfo(name = "site_status") val siteStatus: String? = null,
    @ColumnInfo(name = "cover_at") val coverAt: Long? = null,
    val summary: String? = null,
    @ColumnInfo(name = "end_url") val endUrl: String? = null,
    @ColumnInfo(name = "led_on_url") val ledOnUrl: String? = null,
)

/** Puts the novels downloaded before version 7 on the shelf. Ones only checked for a download stay off it. */
class ShelveDownloads : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) = db.execSQL(SHELVE_DOWNLOADS)
}

internal const val SHELVE_DOWNLOADS =
    "UPDATE offline_novel SET on_shelf = 1 WHERE intent <> 'None' OR EXISTS " +
        "(SELECT 1 FROM offline_chapter c WHERE c.novel_id = offline_novel.id AND c.state <> 'Skipped')"

/**
 * One chapter of an [OfflineNovel], in the list's order. [url] is normalized with
 * [normalizeUrl] and names the chapter everywhere: its saved file, reading progress,
 * bookmarks and highlights. [discovery], [sample] and [state] are separate facts.
 * [sha256], [bytes] and [verifiedAt] describe the saved file and are set only with
 * [ChapterState.Verified]. [error] names why it failed (a ChapterError), [attempts] how often it was tried,
 * and [parts] the addresses of a chapter split over pages, one per line.
 */
@Entity(
    tableName = "offline_chapter",
    foreignKeys = [
        ForeignKey(entity = OfflineNovel::class, parentColumns = ["id"], childColumns = ["novel_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("novel_id"), Index("url", unique = true)],
)
data class OfflineChapter(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "novel_id") val novelId: Long,
    val url: String,
    @ColumnInfo(name = "list_order") val listOrder: Int,
    val title: String?,
    val discovery: Discovery = Discovery.Discovered,
    val sample: SampleResult = SampleResult.NotTested,
    val state: ChapterState = ChapterState.Skipped,
    val sha256: String? = null,
    val bytes: Long? = null,
    @ColumnInfo(name = "verified_at") val verifiedAt: Long? = null,
    val error: String? = null,
    val attempts: Int = 0,
    val parts: String? = null,
)

/**
 * A novel with how many chapters its list has ([total]) and how many of them are saved, failed
 * and still to download, and the size of the saved ones. [number] is the reader's chapter,
 * counted from 1 in the list, or 0 when there is none or the list lacks it. A [followed] novel's
 * list is the chapters opened or downloaded so far; the others had theirs read from an index.
 * It [hasNew] when a check found a chapter after the last listed one, where there was none before.
 */
data class NovelCounts(
    @Embedded val novel: OfflineNovel,
    val total: Int,
    val verified: Int,
    val failed: Int,
    val waiting: Int,
    val bytes: Long,
    val number: Int,
    val followed: Boolean = false,
    val hasNew: Boolean = false,
)

/** What a download changes in an [OfflineChapter]. Its place in the list may move meanwhile. */
data class ChapterWork(
    val id: Long,
    val title: String?,
    val state: ChapterState,
    val sha256: String?,
    val bytes: Long?,
    @ColumnInfo(name = "verified_at") val verifiedAt: Long?,
    val error: String?,
    val attempts: Int,
    val parts: String?,
)

/** A page the reader opened, last [at]: from the history and from Reader Mode's places. */
data class OpenedPage(val url: String, val title: String?, val at: Long)

private const val OPENED_PAGES =
    "SELECT url, title, visited_at AS at FROM history UNION ALL SELECT chapter_url, chapter_title, updated_at FROM chapter_progress"

/** Apart from the flows, these read and write the database on the calling thread, so call them off the main thread. */
@Dao
interface OfflineDao {
    @Query("SELECT * FROM offline_chapter")
    fun chapters(): List<OfflineChapter>

    @Query("SELECT * FROM offline_chapter WHERE url = :url")
    fun chapter(url: String): OfflineChapter?

    @Update(entity = OfflineChapter::class)
    fun updateWork(work: ChapterWork)

    fun updateChapter(chapter: OfflineChapter) =
        updateWork(with(chapter) { ChapterWork(id, title, state, sha256, bytes, verifiedAt, error, attempts, parts) })

    @Query("SELECT url FROM offline_chapter WHERE novel_id = :novelId")
    fun chapterUrls(novelId: Long): List<String>

    /** The next chapter of the novel to download, in the list's order. */
    @Query("SELECT * FROM offline_chapter WHERE novel_id = :novelId AND state = 'Pending' ORDER BY list_order LIMIT 1")
    fun nextPending(novelId: Long): OfflineChapter?

    @Query("SELECT * FROM offline_novel WHERE id = :id")
    fun novel(id: Long): OfflineNovel?

    /** Changes only what the reader asked of the novel, so it can't undo another change to the row. */
    @Query("UPDATE offline_novel SET intent = :intent, pause_reason = :pauseReason, updated_at = :now WHERE id = :id")
    fun setIntent(id: Long, intent: DownloadIntent, pauseReason: String?, now: Long)

    /** Every novel in the offline library, newest first, for the screens. */
    @Query(
        "SELECT n.*, COUNT(c.id) AS total, " +
            "COALESCE(SUM(c.state = 'Verified'), 0) AS verified, " +
            "COALESCE(SUM(c.state = 'Failed'), 0) AS failed, " +
            "COALESCE(SUM(c.state IN ('Pending', 'Downloading', 'Validating')), 0) AS waiting, " +
            "COALESCE(SUM(c.bytes), 0) AS bytes, " +
            "COALESCE(SUM(c.list_order <= (SELECT p.list_order FROM offline_chapter p WHERE p.novel_id = n.id AND p.url = n.place_url)), 0) AS number, " +
            "EXISTS (SELECT 1 FROM offline_chapter f WHERE f.novel_id = n.id AND f.url = n.index_url) AS followed, " +
            "COALESCE(n.end_url = n.led_on_url AND n.end_url = (SELECT l.url FROM offline_chapter l WHERE l.novel_id = n.id " +
            "AND l.discovery = 'Discovered' ORDER BY l.list_order DESC LIMIT 1), 0) AS hasNew " +
            "FROM offline_novel n LEFT JOIN offline_chapter c ON c.novel_id = n.id AND c.discovery = 'Discovered' " +
            "GROUP BY n.id ORDER BY n.id DESC",
    )
    fun novels(): Flow<List<NovelCounts>>

    /** The novel's chapters on its own site, in the list's order, for the screens. */
    @Query("SELECT * FROM offline_chapter WHERE novel_id = :novelId AND discovery = 'Discovered' ORDER BY list_order")
    fun listed(novelId: Long): Flow<List<OfflineChapter>>

    @Query("SELECT * FROM offline_novel WHERE index_url = :indexUrl")
    fun novelAt(indexUrl: String): OfflineNovel?

    @Insert
    fun insertNovel(novel: OfflineNovel): Long

    @Query("UPDATE offline_novel SET report = :report, checked_at = :now WHERE id = :id")
    fun setReport(id: Long, report: String, now: Long)

    @Query("DELETE FROM offline_novel WHERE id = :id")
    fun deleteNovel(id: Long)

    /** The novel that has waited longest among those the reader asked to download. */
    @Query("SELECT * FROM offline_novel WHERE intent = 'Running' ORDER BY updated_at LIMIT 1")
    fun runningNovel(): OfflineNovel?

    /** Stops every running download, as the notification's Pause does, or the system for [pauseReason]. */
    @Query("UPDATE offline_novel SET intent = 'Paused', pause_reason = :pauseReason, updated_at = :now WHERE intent = 'Running'")
    fun pauseRunning(pauseReason: String?, now: Long)

    @Query("SELECT * FROM offline_chapter WHERE novel_id = :novelId")
    fun chaptersOf(novelId: Long): List<OfflineChapter>

    /** A chapter another novel already lists stays with that novel. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertChapters(chapters: List<OfflineChapter>)

    /** Moves the novel's chapters from [from] on in the list's order one place down. */
    @Query("UPDATE offline_chapter SET list_order = list_order + 1 WHERE novel_id = :novelId AND list_order >= :from")
    fun makeRoom(novelId: Long, from: Int)

    @Query(OPENED_PAGES)
    fun openedPages(): List<OpenedPage>

    @Query(OPENED_PAGES)
    fun opened(): Flow<List<OpenedPage>>

    /** Queues the novel's chapters from [from] to [to] in the list's order that aren't saved yet. */
    @Query(
        "UPDATE offline_chapter SET state = 'Pending', attempts = 0, error = NULL WHERE novel_id = :novelId " +
            "AND discovery = 'Discovered' AND state IN ('Skipped', 'Failed') AND list_order BETWEEN :from AND :to",
    )
    fun choose(novelId: Long, from: Int, to: Int)

    /** Takes the chapters still waiting out of the queue. Saved chapters stay. */
    @Query("UPDATE offline_chapter SET state = 'Skipped' WHERE novel_id = :novelId AND state = 'Pending'")
    fun unchoose(novelId: Long)

    @Query("UPDATE offline_chapter SET state = 'Pending', attempts = 0, error = NULL WHERE novel_id = :novelId AND state = 'Failed'")
    fun retryFailed(novelId: Long)

    /** The address of the chapter before [listOrder] in the novel's list. */
    @Query(
        "SELECT url FROM offline_chapter WHERE novel_id = :novelId AND discovery = 'Discovered' AND list_order < :listOrder " +
            "ORDER BY list_order DESC LIMIT 1",
    )
    fun previous(novelId: Long, listOrder: Int): String?

    /** The address of the chapter after [listOrder] in the novel's list. */
    @Query(
        "SELECT url FROM offline_chapter WHERE novel_id = :novelId AND discovery = 'Discovered' AND list_order > :listOrder " +
            "ORDER BY list_order LIMIT 1",
    )
    fun next(novelId: Long, listOrder: Int): String?

    /** The novel on the shelf whose chapter list holds [url], or where the reader stopped at [url]. */
    @Query(
        "SELECT * FROM offline_novel WHERE on_shelf = 1 AND (place_url = :url OR id = " +
            "(SELECT novel_id FROM offline_chapter WHERE url = :url AND discovery = 'Discovered')) ORDER BY place_url = :url LIMIT 1",
    )
    fun novelWith(url: String): OfflineNovel?

    /** How many chapters the novel's list has up to and including [url]; 0 when it isn't listed. */
    @Query(
        "SELECT COUNT(*) FROM offline_chapter c JOIN offline_chapter here ON here.url = :url AND here.novel_id = :novelId " +
            "WHERE c.novel_id = :novelId AND c.discovery = 'Discovered' AND c.list_order <= here.list_order",
    )
    fun numberOf(novelId: Long, url: String): Int

    @Query("UPDATE offline_novel SET on_shelf = 1 WHERE id = :id")
    fun shelve(id: Long)

    @Query("DELETE FROM offline_chapter WHERE id = :id")
    fun deleteChapter(id: Long)

    @Query("UPDATE offline_novel SET title = :title WHERE id = :id")
    fun setTitle(id: Long, title: String)

    /** Gives the novel its new addresses, and forgets the report on the old ones. */
    @Query(
        "UPDATE offline_novel SET site_domain = :site, index_url = :indexUrl, page_url = :pageUrl, place_url = :placeUrl, " +
            "end_url = :endUrl, led_on_url = :ledOnUrl, report = NULL, checked_at = NULL WHERE id = :id",
    )
    fun setAddress(id: Long, site: String, indexUrl: String, pageUrl: String?, placeUrl: String?, endUrl: String?, ledOnUrl: String?)

    @Query("UPDATE offline_chapter SET url = :to, parts = NULL WHERE url = :from")
    fun moveChapter(from: String, to: String)

    @Query("UPDATE OR REPLACE chapter_progress SET chapter_url = :to, site_domain = :site WHERE chapter_url = :from")
    fun moveProgress(from: String, to: String, site: String)

    @Query("UPDATE highlight SET chapter_url = :to WHERE chapter_url = :from")
    fun moveHighlights(from: String, to: String)

    @Query("UPDATE OR REPLACE bookmark SET url_key = :to, url = :to WHERE url_key = :from")
    fun moveBookmark(from: String, to: String)

    @Query("UPDATE history SET url = :to WHERE url = :from")
    fun moveHistory(from: String, to: String)

    @Query("UPDATE OR REPLACE finished SET part = :to WHERE part = :from")
    fun moveFinished(from: String, to: String)

    /** The reading stats name a novel by its address. */
    @Query("UPDATE reading_session SET item = :to WHERE item = :from")
    fun moveSessions(from: String, to: String)

    @Query("UPDATE finished SET item = :to WHERE item = :from")
    fun moveFinishedOf(from: String, to: String)

    @Query("UPDATE offline_novel SET status = :status WHERE id = :id")
    fun setStatus(id: Long, status: String)

    @Query("UPDATE offline_novel SET page_url = :pageUrl WHERE id = :id")
    fun setPage(id: Long, pageUrl: String)

    @Query("UPDATE offline_novel SET site_status = :siteStatus WHERE id = :id")
    fun setSiteStatus(id: Long, siteStatus: String)

    @Query("UPDATE offline_novel SET cover_at = :now WHERE id = :id")
    fun setCover(id: Long, now: Long)

    @Query("UPDATE offline_novel SET summary = :summary WHERE id = :id")
    fun setSummary(id: Long, summary: String)

    /** Keeps that the chapter at [url], the last listed, had none after it. */
    @Query("UPDATE offline_novel SET end_url = :url, led_on_url = NULL WHERE id = :id")
    fun setEnd(id: Long, url: String)

    /** Keeps that the chapter at [url], the last listed, had one after it. */
    @Query("UPDATE offline_novel SET led_on_url = :url WHERE id = :id")
    fun setLedOn(id: Long, url: String)

    /** Changes only where the reader stopped, so it can't undo a download's change to the row. */
    @Query(
        "UPDATE offline_novel SET place_url = :url, place_title = :title, place_mode = :mode, place_text = :text, " +
            "place_percent = :percent, read_at = :now WHERE id = :id",
    )
    fun setPlace(id: Long, url: String, title: String?, mode: String, text: String?, percent: Float, now: Long)

    @Query("SELECT * FROM offline_novel WHERE on_shelf = 1")
    fun shelved(): List<OfflineNovel>

    /** The chapter of the novel last read in Reader Mode. */
    @Query(
        "SELECT p.* FROM chapter_progress p JOIN offline_chapter c ON c.url = p.chapter_url " +
            "WHERE c.novel_id = :id ORDER BY p.updated_at DESC LIMIT 1",
    )
    fun lastRead(id: Long): ChapterProgress?

    @Query("SELECT status FROM novel_status WHERE site_domain = :siteDomain AND novel_title = :novelTitle")
    fun statusOf(siteDomain: String, novelTitle: String): String?

    /** Forgets the novel's saved chapters and the ones waiting; their files are deleted apart. */
    @Query(
        "UPDATE offline_chapter SET state = 'Skipped', sha256 = NULL, bytes = NULL, verified_at = NULL, error = NULL, attempts = 0 " +
            "WHERE novel_id = :novelId",
    )
    fun forgetSaved(novelId: Long)

    @Query("DELETE FROM chapter_progress WHERE chapter_url IN (SELECT url FROM offline_chapter WHERE novel_id = :novelId)")
    fun forgetProgress(novelId: Long)
}

/** Whether [novel]'s list is the chapters opened or downloaded so far, as [NovelCounts.followed] says. */
fun OfflineDao.isFollowed(novel: OfflineNovel): Boolean = chapter(novel.indexUrl)?.novelId == novel.id
