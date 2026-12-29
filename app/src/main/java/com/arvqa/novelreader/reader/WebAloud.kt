package com.arvqa.novelreader.reader

import android.net.Uri
import com.arvqa.novelreader.NovelReaderApp
import com.arvqa.novelreader.browser.BrowseMode
import com.arvqa.novelreader.data.ChapterProgress
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.extract.ChapterExtractor
import com.arvqa.novelreader.extract.ExtractionResult
import com.arvqa.novelreader.extract.chapterOrNull
import com.arvqa.novelreader.novels.PageKind
import com.arvqa.novelreader.novels.pageKind
import com.arvqa.novelreader.offline.OfflineChapters
import com.arvqa.novelreader.offline.Page
import com.arvqa.novelreader.offline.errorText
import com.arvqa.novelreader.offline.problemOf
import com.arvqa.novelreader.stats.ReadItem
import com.arvqa.novelreader.stats.readPart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The web novel [item] for read aloud. Its chapters come from the phone when they are downloaded or
 * among the [saved] ones, and with [onlyDownloaded] from nowhere else, or else from their pages, opened out of sight.
 */
fun webAloud(app: NovelReaderApp, saved: OfflineChapters, item: ReadItem, onlyDownloaded: Boolean) = AloudTitle(
    item = item,
    next = { chapter ->
        withContext(Dispatchers.IO) {
            // Its novel's list may have grown since the chapter was opened.
            val url = app.downloads.alongList(chapter).nextUrl
            when {
                url == null || normalizeUrl(url) == normalizeUrl(chapter.url) -> null
                else -> app.downloads.open(url) ?: if (onlyDownloaded) null else saved.get(url)?.let(app.downloads::alongList) ?: load(app, url)
            }
        }
    },
    heard = { chapter, paragraph -> CoroutineScope(Dispatchers.IO).launch { keepPlace(app, chapter, paragraph) } },
    ended = { app.stats.finish(item, it.readPart) },
)

/** Reads the chapter at [url] from its page, which joins its novel's list as one opened by the reader does. */
private fun load(app: NovelReaderApp, url: String): Chapter? {
    val page = app.downloads.load(url)
    problemOf(page, url)?.let { error(errorText(it)) }
    val chapter = chapterOn(page, app.settings.readerSelectorFor(page.url)) ?: return null
    val kind = pageKind(page.html, page.url) as? PageKind.Chapter
    if (kind != null) app.shelf.novelOf(page.url, kind, null)?.let { app.shelf.grow(page.url, kind, it.id) }
    return app.downloads.alongList(chapter)
}

/** The chapter on [page], or null when it shows none, as where the last chapter's Next leads to the novel's own page. */
internal fun chapterOn(page: Page, selector: String?): Chapter? {
    val result = ChapterExtractor.extract(page.html, page.url, selector)
    // Text the app isn't sure of is read only from a page that is a chapter for certain.
    return result.chapterOrNull?.takeIf { it.blocks.isNotEmpty() && (result is ExtractionResult.Success || pageKind(page.html, page.url) is PageKind.Chapter) }
}

private suspend fun keepPlace(app: NovelReaderApp, chapter: Chapter, paragraph: Int) {
    val percent = (paragraph + 1f) / chapter.blocks.size
    app.database.chapterProgress().save(
        ChapterProgress(
            chapterUrl = normalizeUrl(chapter.url),
            siteDomain = Uri.parse(chapter.url).host.orEmpty(),
            novelTitle = chapter.novelTitle,
            chapterTitle = chapter.chapterTitle,
            paragraphIndex = paragraph,
            percent = percent,
            updatedAt = System.currentTimeMillis(),
        ),
    )
    app.shelf.savePlace(chapter.url, chapter.chapterTitle, BrowseMode.Reader, textOf(chapter.blocks[paragraph]).takeIf { paragraph > 0 }, percent)
}
