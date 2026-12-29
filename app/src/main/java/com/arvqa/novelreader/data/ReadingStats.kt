package com.arvqa.novelreader.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import com.arvqa.novelreader.stats.ReadingKind
import kotlinx.coroutines.flow.Flow

/**
 * One sitting with one title on one [day], which counts from 1970 in the phone's time zone. [item]
 * names the title: the address of a novel on the shelf, a site and title for one that isn't, or a
 * book's fingerprint. It is no link to the title's row, so a title that is removed keeps its stats.
 * [readMs] is the time with it on the screen and [listenedMs] the time it was read aloud.
 * [amount] is what was read: characters of a web novel, pages of a book or comic.
 */
@Entity(tableName = "reading_session")
data class ReadingSession(
    @PrimaryKey @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "ended_at") val endedAt: Long,
    val day: Long,
    val kind: ReadingKind,
    val item: String,
    val title: String,
    @ColumnInfo(name = "read_ms") val readMs: Long = 0,
    @ColumnInfo(name = "listened_ms") val listenedMs: Long = 0,
    val amount: Int = 0,
) {
    val totalMs: Long get() = readMs + listenedMs
}

/**
 * Something read to its end for the first time: a chapter, or with [whole] a book. [part] names it: a
 * chapter's normalized address, a book's fingerprint, or that and the name of a comic's chapter.
 * [item] is the title it belongs to, as in [ReadingSession].
 */
@Entity(tableName = "finished")
data class Finished(
    @PrimaryKey val part: String,
    val kind: ReadingKind,
    val item: String,
    val whole: Boolean,
    val day: Long,
    @ColumnInfo(name = "finished_at") val finishedAt: Long,
)

@Dao
interface StatsDao {
    @Query("SELECT * FROM reading_session ORDER BY started_at")
    fun sessions(): Flow<List<ReadingSession>>

    /** The latest sessions in which something of [kind] was read and not listened to, the newest first. */
    @Query("SELECT * FROM reading_session WHERE kind = :kind AND listened_ms = 0 AND amount > 0 ORDER BY started_at DESC LIMIT 200")
    fun readingOf(kind: ReadingKind): Flow<List<ReadingSession>>

    @Upsert
    suspend fun save(session: ReadingSession)

    @Query("SELECT * FROM finished")
    fun finished(): Flow<List<Finished>>

    /** Does nothing when it was finished before. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun finish(finished: Finished)

    /** Gives the shelved novel at [indexUrl] the sessions it had under its site and title, before it was added. */
    @Query(
        "UPDATE reading_session SET item = :indexUrl WHERE kind = 'WebNovel' AND item IN (SELECT p.site_domain || '/' || p.novel_title " +
            "FROM chapter_progress p JOIN offline_chapter c ON c.url = p.chapter_url JOIN offline_novel n ON n.id = c.novel_id WHERE n.index_url = :indexUrl)",
    )
    suspend fun adoptSessions(indexUrl: String)

    /** The same for the chapters finished. */
    @Query(
        "UPDATE finished SET item = :indexUrl WHERE item <> :indexUrl AND part IN (SELECT c.url FROM offline_chapter c " +
            "JOIN offline_novel n ON n.id = c.novel_id WHERE n.index_url = :indexUrl)",
    )
    suspend fun adoptFinished(indexUrl: String)

    @Query("DELETE FROM reading_session")
    suspend fun clearSessions()

    @Query("DELETE FROM finished")
    suspend fun clearFinished()
}
