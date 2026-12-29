package com.arvqa.novelreader.novels

import com.arvqa.novelreader.browser.BrowseMode
import com.arvqa.novelreader.data.ChapterProgress
import com.arvqa.novelreader.data.DownloadIntent
import com.arvqa.novelreader.data.NovelCounts
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.library.ReadingStatus
import com.arvqa.novelreader.library.matches
import com.arvqa.novelreader.library.searchWords
import com.arvqa.novelreader.offline.hostOf
import com.arvqa.novelreader.offline.numberIn

/** How the shelf is sorted. */
enum class NovelSort(val label: String) { LastRead("Last read"), Title("Title"), Added("Date added") }

/**
 * A novel as the shelf shows it: one that was added ([counts]), or one that was only ever read
 * ([progress], its last chapter in Reader Mode).
 */
data class ShelfItem(
    val key: String,
    val title: String,
    val site: String,
    val status: ReadingStatus,
    val readAt: Long?,
    val counts: NovelCounts? = null,
    val progress: ChapterProgress? = null,
) {
    /** The chapter the reader stopped in. */
    val chapterUrl: String? get() = counts?.novel?.placeUrl ?: progress?.chapterUrl
    val percent: Float get() = counts?.novel?.placePercent ?: progress?.percent ?: 0f
    private val chapterTitle: String? get() = counts?.novel?.placeTitle ?: progress?.chapterTitle

    /** The reader's chapter in a few words, such as "Chapter 20 · The Ferryman". */
    val chapter: String get() {
        val name = chapterTitle?.let(::splitChapter)
        // A place in a list of the chapters opened isn't the chapter's number.
        val number = if (counts?.followed == true) name?.first else counts?.number?.takeIf { it > 0 }?.let { name?.first ?: it }
        return when {
            number != null -> listOfNotNull("Chapter $number", name?.second).joinToString(" · ")
            else -> chapterTitle?.ifEmpty { null } ?: "Last chapter"
        }
    }

    /** The line under the site: a new chapter, where the reader is, what is saved and the status. */
    val line: String get() {
        if (counts == null) return listOfNotNull(chapter, status.label.takeIf { status != ReadingStatus.Reading }).joinToString(" · ")
        val total = "%,d".format(java.util.Locale.US, counts.total)
        val started = chapterUrl != null
        return listOfNotNull(
            "New chapter".takeIf { counts.hasNew },
            when {
                !started && (counts.total == 0 || counts.followed) -> "Not started"
                !started -> "Not started · $total chapters"
                counts.number > 0 && !counts.followed -> "Chapter ${counts.number} of $total"
                else -> chapter
            },
            "${counts.verified} saved".takeIf { counts.verified > 0 },
            when (counts.novel.intent) {
                DownloadIntent.Running -> "Downloading"
                DownloadIntent.Paused -> "Paused"
                else -> null
            },
            status.label.takeIf { started || counts.novel.status != null },
        ).joinToString(" · ")
    }
}

/** The mode the reader's place in the novel was last read in, or null when there is none. */
internal val NovelCounts.readingMode: BrowseMode? get() = novel.placeMode?.let { name -> BrowseMode.entries.find { it.name == name } }

/** The shelf: the added [novels] and the [unlisted] ones, whose statuses are kept by site and title in [statusOf]. */
fun shelfItems(novels: List<NovelCounts>, unlisted: List<ChapterProgress>, statusOf: Map<Pair<String, String>, ReadingStatus>): List<ShelfItem> =
    novels.filter { it.novel.onShelf }.map {
        ShelfItem(
            "novel:${it.novel.id}", it.novel.title ?: it.novel.siteDomain, it.novel.siteDomain,
            ReadingStatus.from(it.novel.status), it.novel.readAt, counts = it,
        )
    } + unlisted.map {
        ShelfItem(
            "read:${it.chapterUrl}", it.novelTitle ?: it.siteDomain, hostOf("https://${it.siteDomain}") ?: it.siteDomain,
            statusOf[it.siteDomain to it.novelTitle.orEmpty()] ?: ReadingStatus.Reading, it.updatedAt, progress = it,
        )
    }

/** The one of [items] read last, to go on with, or null when none was. */
fun lastRead(items: List<ShelfItem>): ShelfItem? = items.filter { it.readAt != null && it.chapterUrl != null }.maxByOrNull { it.readAt!! }

/** The items that match the search [query] and [status], sorted by [sort]. */
fun shown(items: List<ShelfItem>, query: String, status: ReadingStatus?, sort: NovelSort): List<ShelfItem> {
    val words = searchWords(query)
    val found = items.filter { (status == null || it.status == status) && matches(words, it.title, it.site, it.chapter) }
    return when (sort) {
        NovelSort.LastRead -> found.sortedByDescending { it.readAt ?: it.counts?.novel?.updatedAt ?: 0 }
        NovelSort.Title -> found.sortedBy { it.title.lowercase() }
        // A novel's id counts up as novels are added; ones not added come last, latest read first.
        NovelSort.Added -> found.sortedByDescending { it.counts?.novel?.id ?: -1 }
    }
}

private val NUMBERED_TITLE = Regex("^(?:chapter|episode|ch|ep)[\\s.]*(\\d+(?:\\.\\d+)?)\\b[\\s:.–—-]*(.*)$", RegexOption.IGNORE_CASE)

/** "Chapter 20: The Ferryman" as "20" and "The Ferryman", or null for a title that doesn't start with its number. */
internal fun splitChapter(title: String): Pair<String, String?>? =
    NUMBERED_TITLE.matchEntire(title.trim())?.let { it.groupValues[1] to it.groupValues[2].ifBlank { null } }

/**
 * A chapter's row in its novel's list: "20. The Ferryman". [position] is its place in the list,
 * counted from 1, or null when that isn't its number; without a title it is then named by its [url].
 */
internal fun rowTitle(position: Int?, title: String?, url: String): String {
    val name = title?.let(::splitChapter)
    if (name == null && position != null) return "$position. ${title?.ifEmpty { null } ?: "Chapter $position"}"
    if (name == null) return title?.ifEmpty { null } ?: numberIn(null, url)?.let { "Chapter ${it.toString().removeSuffix(".0")}" } ?: url.substringAfter("://")
    return name.second?.let { "${name.first}. $it" } ?: title
}

/** How a novel's chapter list is sorted. */
enum class ChapterSort(val label: String) {
    First("First to last"), Last("Last to first"), LastRead("Last read"), Added("Recently added"), Downloaded("Downloaded first")
}

/**
 * [chapters], given in the novel's order, sorted by [sort], ones alike staying in that order. [readAt]
 * tells when each address was last opened, and [saved] which chapters are downloaded.
 */
fun sorted(chapters: List<OfflineChapter>, sort: ChapterSort, readAt: Map<String, Long>, saved: (OfflineChapter) -> Boolean): List<OfflineChapter> = when (sort) {
    ChapterSort.First -> chapters
    ChapterSort.Last -> chapters.reversed()
    ChapterSort.LastRead -> chapters.sortedByDescending { readAt[it.url] ?: 0 }
    // A chapter's id counts up as chapters are added.
    ChapterSort.Added -> chapters.sortedByDescending { it.id }
    ChapterSort.Downloaded -> chapters.sortedByDescending(saved)
}

/** The letter on a novel's tile: the first of its title, passing over "The", "A" and "An". */
internal fun initialOf(title: String): String {
    val name = title.trim().replace(Regex("^(the|an?)\\s+", RegexOption.IGNORE_CASE), "")
    return name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"
}
