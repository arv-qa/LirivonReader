package com.arvqa.novelreader.novels

import com.arvqa.novelreader.data.ChapterProgress
import com.arvqa.novelreader.data.DownloadIntent
import com.arvqa.novelreader.data.NovelCounts
import com.arvqa.novelreader.library.ReadingStatus
import com.arvqa.novelreader.library.matches
import com.arvqa.novelreader.library.searchWords
import com.arvqa.novelreader.offline.hostOf

/** How the shelf is sorted. */
enum class NovelSort(val label: String) { LastRead("Last read"), Title("Title"), Added("Date added") }

/**
 * A novel as the shelf shows it: one with its index ([counts]), or one that was only ever read
 * ([progress], its last chapter in Reader Mode), whose index the app doesn't know yet.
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
        val number = counts?.number?.takeIf { it > 0 }
        return when {
            number != null -> listOfNotNull("Chapter ${name?.first ?: number}", name?.second).joinToString(" · ")
            else -> chapterTitle ?: "Last chapter"
        }
    }

    /** The line under the site: where the reader is, what is saved and the status. */
    val line: String get() {
        if (counts == null) return listOfNotNull(chapter, status.label.takeIf { status != ReadingStatus.Reading }).joinToString(" · ")
        val total = "%,d".format(java.util.Locale.US, counts.total)
        val started = chapterUrl != null
        return listOfNotNull(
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

/** The shelf: [novels] with an index and the [unlisted] ones, whose statuses are kept by site and title in [statusOf]. */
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

/** The items that match the search [query] and [status], sorted by [sort]. */
fun shown(items: List<ShelfItem>, query: String, status: ReadingStatus?, sort: NovelSort): List<ShelfItem> {
    val words = searchWords(query)
    val found = items.filter { (status == null || it.status == status) && matches(words, it.title, it.site, it.chapter) }
    return when (sort) {
        NovelSort.LastRead -> found.sortedByDescending { it.readAt ?: it.counts?.novel?.updatedAt ?: 0 }
        NovelSort.Title -> found.sortedBy { it.title.lowercase() }
        // A novel's id counts up as novels are added; ones without an index come last, latest read first.
        NovelSort.Added -> found.sortedByDescending { it.counts?.novel?.id ?: -1 }
    }
}

private val NUMBERED_TITLE = Regex("^(?:chapter|episode|ch|ep)[\\s.]*(\\d+(?:\\.\\d+)?)\\b[\\s:.–—-]*(.*)$", RegexOption.IGNORE_CASE)

/** "Chapter 20: The Ferryman" as "20" and "The Ferryman", or null for a title that doesn't start with its number. */
internal fun splitChapter(title: String): Pair<String, String?>? =
    NUMBERED_TITLE.matchEntire(title.trim())?.let { it.groupValues[1] to it.groupValues[2].ifBlank { null } }

/** A chapter's row in its novel's list: "20. The Ferryman". [position] is its place in the list, counted from 1. */
internal fun rowTitle(position: Int, title: String?): String {
    val name = title?.let(::splitChapter) ?: return "$position. ${title?.ifEmpty { null } ?: "Chapter $position"}"
    return name.second?.let { "${name.first}. $it" } ?: title
}

/** The letter on a novel's tile: the first of its title, passing over "The", "A" and "An". */
internal fun initialOf(title: String): String {
    val name = title.trim().replace(Regex("^(the|an?)\\s+", RegexOption.IGNORE_CASE), "")
    return name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"
}
