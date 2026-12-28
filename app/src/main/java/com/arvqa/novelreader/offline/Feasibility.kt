package com.arvqa.novelreader.offline

import com.arvqa.novelreader.data.OfflineChapter

/** Whether a novel's chapters can be downloaded, as far as a check of a few of them can tell. */
enum class Outcome { Supported, Partial, Unsupported, Inconclusive }

/** A chapter the check tried with the downloader's own [ChapterFetcher]: [error] is null when it passed, [bytes] its saved size. */
data class Sample(val url: String, val title: String, val error: ChapterError?, val bytes: Int)

/**
 * What a feasibility check found: how the few chapters it tested ([samples]) went. An untested
 * chapter is not known to work; each one is checked as it downloads.
 */
data class Report(val outcome: Outcome, val samples: List<Sample>) {
    val passed get() = samples.count { it.error == null }
    val failed get() = samples.size - passed

    /** The least and most storage [chapters] chapters may take, from the smallest and largest sample that passed. */
    fun estimate(chapters: Int): LongRange? {
        val sizes = samples.filter { it.error == null }.map { it.bytes }
        return if (sizes.isEmpty()) null else chapters.toLong() * sizes.min()..chapters.toLong() * sizes.max()
    }

    /** The outcome, then one tab-separated line per sample. No line holds a tab or line break of its own. */
    fun encode(): String = (
        listOf("$FORMAT\t$outcome") +
            samples.map { listOf(it.url, it.title.replace(SEPARATORS, " "), it.error ?: "", it.bytes).joinToString("\t") }
        ).joinToString("\n")

    companion object {
        /** Reports in the older format, which also told of an index, are made again. */
        private const val FORMAT = "report 2"
        private val SEPARATORS = Regex("[\\t\\n\\r]")

        fun decode(text: String): Report? = runCatching {
            val lines = text.split('\n')
            val (format, outcome) = lines[0].split('\t')
            if (format != FORMAT) return null
            Report(
                Outcome.valueOf(outcome),
                lines.drop(1).map { line ->
                    val (url, title, error, bytes) = line.split('\t')
                    Sample(url, title, error.ifEmpty { null }?.let(ChapterError::valueOf), bytes.toInt())
                },
            )
        }.getOrNull()
    }
}

/**
 * Fetches the first, middle and last of [chapters] and two between them with [fetcher], which is
 * how a download fetches them too, and stops early at a failure that needs the reader.
 */
fun checkChapters(chapters: List<OfflineChapter>, fetcher: ChapterFetcher): Report {
    val urls = chapters.mapTo(HashSet()) { it.url }
    val samples = ArrayList<Sample>()
    for (chapter in samplesOf(chapters)) {
        val sample = when (val fetched = fetcher.fetch(chapter.url, chapter.title) { it in urls }) {
            is Fetched.Ok -> Sample(chapter.url, chapter.title.orEmpty(), null, encodeChapter(fetched.chapter, 0).toByteArray().size)
            is Fetched.Failed -> Sample(chapter.url, chapter.title.orEmpty(), fetched.error, 0)
        }
        samples += sample
        if (sample.error?.pause == true) break
    }
    val errors = samples.mapNotNull { it.error }
    val outcome = when {
        errors.any { it.pause } -> Outcome.Unsupported
        errors.any { it.retry } -> Outcome.Inconclusive
        errors.size == samples.size -> Outcome.Unsupported
        errors.isNotEmpty() -> Outcome.Partial
        else -> Outcome.Supported
    }
    return Report(outcome, samples)
}

/** The first, middle and last of [chapters] and the two at the quarter points; all of them when there are five or fewer. */
internal fun samplesOf(chapters: List<OfflineChapter>): List<OfflineChapter> {
    val last = chapters.lastIndex
    if (chapters.isEmpty()) return emptyList()
    return listOf(0, last / 2, last, last / 4, last - last / 4).distinct().map { chapters[it] }
}
