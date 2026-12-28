package com.arvqa.novelreader.offline

import com.arvqa.novelreader.novels.CHAPTER

/**
 * Whether the Next or Previous link of the chapter at [from] to [to] can lead to another chapter
 * of the novel: the same site and folder, but for their numbers. Both are normalized. A last
 * chapter's Next often leads to the novel's index instead.
 */
internal fun mayFollow(from: String, to: String): Boolean =
    to != from && hostOf(to) == hostOf(from) && runCatching { ChapterIndex.shapeOf(to) == ChapterIndex.shapeOf(from) }.getOrDefault(false)

/**
 * Whether the page at [url] titled [title] is of the same novel as the chapter beside it, titled
 * [beside]. On a blog, whose addresses hold a date, Next leads to whatever was posted next, so both
 * have to name a chapter after the same words. Elsewhere Next stays in the novel.
 */
internal fun sameNovel(url: String, title: String?, beside: String?): Boolean {
    if (!DATED.containsMatchIn(url)) return true
    fun novel(text: String?) = text?.let { CHAPTER.find(it) }?.let { text.substring(0, it.range.first).trim().lowercase() }
    return novel(title) != null && novel(title) == novel(beside)
}

/** A chapter page's heading as its name in the list, or "" when it doesn't read like a chapter's, such as the novel's own name. */
internal fun listTitle(heading: String?): String = heading?.takeIf { CHAPTER_TEXT.containsMatchIn(it) }.orEmpty()

private val DATED = Regex("/20\\d\\d/\\d\\d/")
