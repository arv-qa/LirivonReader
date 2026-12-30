package com.arvqa.novelreader.data

import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Embedded
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Database(
    entities = [
        ChapterProgress::class, Bookmark::class, HistoryEntry::class, Highlight::class, NovelStatus::class,
        OfflineNovel::class, OfflineChapter::class,
        Book::class, BookCategory::class, BookCategoryLink::class, BookMark::class, BookVisit::class,
        ReadingSession::class, Finished::class,
    ],
    version = 11,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6, spec = ShelveDownloads::class), AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9), AutoMigration(from = 9, to = 10), AutoMigration(from = 10, to = 11),
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun chapterProgress(): ChapterProgressDao
    abstract fun bookmarks(): BookmarkDao
    abstract fun history(): HistoryDao
    abstract fun highlights(): HighlightDao
    abstract fun novelStatuses(): NovelStatusDao
    abstract fun offline(): OfflineDao
    abstract fun books(): BookDao
    abstract fun bookShelf(): BookShelfDao
    abstract fun stats(): StatsDao
}

/**
 * Where the reader stopped in a chapter. [chapterUrl] is normalized with [normalizeUrl].
 * A novel is the chapters that share [siteDomain] and [novelTitle].
 */
@Entity(tableName = "chapter_progress")
data class ChapterProgress(
    @PrimaryKey @ColumnInfo(name = "chapter_url") val chapterUrl: String,
    @ColumnInfo(name = "site_domain") val siteDomain: String,
    @ColumnInfo(name = "novel_title") val novelTitle: String?,
    @ColumnInfo(name = "chapter_title") val chapterTitle: String?,
    @ColumnInfo(name = "paragraph_index") val paragraphIndex: Int,
    val percent: Float,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

/** Sites can give all their novels one name, so a chapter counts as a shelved novel's only by its address. */
private const val NOT_SHELVED =
    "chapter_url NOT IN (SELECT c.url FROM offline_chapter c JOIN offline_novel n ON n.id = c.novel_id WHERE n.on_shelf = 1) " +
        "AND chapter_url NOT IN (SELECT place_url FROM offline_novel WHERE on_shelf = 1 AND place_url IS NOT NULL)"

@Dao
interface ChapterProgressDao {
    @Query("SELECT * FROM chapter_progress WHERE chapter_url = :chapterUrl")
    suspend fun get(chapterUrl: String): ChapterProgress?

    @Query("SELECT * FROM chapter_progress")
    suspend fun all(): List<ChapterProgress>

    @Upsert
    suspend fun save(progress: ChapterProgress)

    /** The latest chapter read in each novel whose chapter list isn't on the shelf, most recent first. */
    @Query(
        """SELECT * FROM chapter_progress WHERE updated_at IN
           (SELECT MAX(updated_at) FROM chapter_progress WHERE $NOT_SHELVED GROUP BY site_domain, novel_title)
           AND $NOT_SHELVED ORDER BY updated_at DESC""",
    )
    fun unlisted(): Flow<List<ChapterProgress>>

    @Query("DELETE FROM chapter_progress WHERE site_domain = :siteDomain AND novel_title IS :novelTitle AND $NOT_SHELVED")
    suspend fun deleteNovel(siteDomain: String, novelTitle: String?)
}

/** A page the user saved. [key] is the page's URL normalized with [normalizeUrl]. */
@Entity(tableName = "bookmark")
data class Bookmark(
    @PrimaryKey @ColumnInfo(name = "url_key") val key: String,
    val url: String,
    val title: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmark ORDER BY created_at DESC")
    fun all(): Flow<List<Bookmark>>

    @Query("SELECT EXISTS(SELECT 1 FROM bookmark WHERE url_key = :key)")
    fun isSaved(key: String): Flow<Boolean>

    @Upsert
    suspend fun save(bookmark: Bookmark)

    @Query("DELETE FROM bookmark WHERE url_key = :key")
    suspend fun delete(key: String)
}

/** A page visit. [mode] is the [com.arvqa.novelreader.browser.BrowseMode] name it was read in. */
@Entity(tableName = "history")
data class HistoryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String?,
    @ColumnInfo(name = "visited_at") val visitedAt: Long,
    val mode: String,
)

const val HISTORY_DAYS = 90
const val HISTORY_MAX_ROWS = 5000

@Dao
abstract class HistoryDao {
    @Query("SELECT * FROM history ORDER BY visited_at DESC")
    abstract fun all(): Flow<List<HistoryEntry>>

    suspend fun record(entry: HistoryEntry) = recordAll(listOf(entry))

    /** Adds [entries], the oldest first. Keeps one row per page, its latest visit, within [HISTORY_DAYS] and [HISTORY_MAX_ROWS]. */
    @Transaction
    open suspend fun recordAll(entries: List<HistoryEntry>) {
        val latest = entries.associateBy { it.url }.values
        // In parts, as Android limits how many values one statement takes.
        latest.chunked(500).forEach { part -> deleteUrls(part.map { it.url }) }
        insert(latest.toList())
        prune((entries.lastOrNull() ?: return).visitedAt - HISTORY_DAYS * 24 * 60 * 60 * 1000L, HISTORY_MAX_ROWS)
    }

    @Query("DELETE FROM history WHERE id = :id")
    abstract suspend fun delete(id: Long)

    @Query("DELETE FROM history")
    abstract suspend fun clear()

    @Insert
    abstract suspend fun insert(entries: List<HistoryEntry>)

    @Query("DELETE FROM history WHERE url IN (:urls)")
    abstract suspend fun deleteUrls(urls: List<String>)

    @Query(
        """DELETE FROM history WHERE visited_at < :before OR id NOT IN
           (SELECT id FROM history ORDER BY visited_at DESC LIMIT :keep)""",
    )
    abstract suspend fun prune(before: Long, keep: Int)
}

/**
 * Highlighted text in a Reader Mode chapter: characters [start] to [end] of paragraph
 * [block], which read [text] when it was made, so it can be found again if the page
 * changes. [chapterUrl] is normalized with [normalizeUrl]; [color] indexes the Reader's colours.
 */
@Entity(tableName = "highlight", indices = [Index("chapter_url")])
data class Highlight(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "chapter_url") val chapterUrl: String,
    val block: Int,
    val start: Int,
    val end: Int,
    val text: String,
    val color: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/** A highlight with the names of the novel and the chapter it is in, as far as they are known. */
data class WebHighlight(
    @Embedded val highlight: Highlight,
    @ColumnInfo(name = "novel_title") val novel: String?,
    @ColumnInfo(name = "chapter_title") val chapter: String?,
)

@Dao
interface HighlightDao {
    @Query("SELECT * FROM highlight WHERE chapter_url = :chapterUrl")
    fun forChapter(chapterUrl: String): Flow<List<Highlight>>

    @Query("SELECT * FROM highlight")
    suspend fun all(): List<Highlight>

    /** Every highlight in reading order, as far as a novel's list knows it. */
    @Query(
        """SELECT h.*, COALESCE(n.title, p.novel_title) AS novel_title, COALESCE(c.title, p.chapter_title) AS chapter_title
           FROM highlight h LEFT JOIN offline_chapter c ON c.url = h.chapter_url LEFT JOIN offline_novel n ON n.id = c.novel_id
           LEFT JOIN chapter_progress p ON p.chapter_url = h.chapter_url
           ORDER BY c.list_order, h.chapter_url, h.block, h.start""",
    )
    fun titled(): Flow<List<WebHighlight>>

    @Insert
    suspend fun insert(highlight: Highlight)

    @Delete
    suspend fun delete(highlights: List<Highlight>)
}

/**
 * Where the reader is with a novel, such as Completed: a [com.arvqa.novelreader.library.ReadingStatus]
 * name. A novel is a [siteDomain] and [novelTitle], as in [ChapterProgress], with "" for no title.
 */
@Entity(tableName = "novel_status", primaryKeys = ["site_domain", "novel_title"])
data class NovelStatus(
    @ColumnInfo(name = "site_domain") val siteDomain: String,
    @ColumnInfo(name = "novel_title") val novelTitle: String,
    val status: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Dao
interface NovelStatusDao {
    @Query("SELECT * FROM novel_status")
    fun all(): Flow<List<NovelStatus>>

    @Upsert
    suspend fun save(status: NovelStatus)

    @Query("DELETE FROM novel_status WHERE site_domain = :siteDomain AND novel_title = :novelTitle")
    suspend fun delete(siteDomain: String, novelTitle: String)
}
