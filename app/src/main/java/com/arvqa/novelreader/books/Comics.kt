package com.arvqa.novelreader.books

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import org.readium.r2.shared.publication.Locator

/** How the pages of a comic follow each other. */
enum class ComicDirection(val label: String) {
    LeftToRight("Left to right"),
    RightToLeft("Right to left"),
    Webtoon("Webtoon (scroll down)");

    companion object {
        fun from(name: String?) = entries.firstOrNull { it.name == name } ?: LeftToRight
    }
}

/** A file in a folder the reader chose, in the folder [parent]. */
class FoundFile(val uri: Uri, val name: String, val parent: Uri)

/** The chapter at [index] of [count] in a comic. [name] is that of its file, without the ending. */
class ComicChapter(val name: String, val index: Int, val count: Int)

/** A comic with a file for each chapter, in reading order. */
class ComicFolder(private val context: Context, private val files: List<FoundFile>) {
    val chapters: List<ComicChapter> = files.mapIndexed { i, file -> ComicChapter(titleFrom(file.name), i, files.size) }

    /** Opens the pages of the chapter at [index]. Close them when done. One that can't be read has a page saying so. */
    suspend fun open(index: Int): PageBook = comicAt(context, files[index].uri) ?: Unreadable
}

private object Unreadable : PageBook(1, hasText = false) {
    override suspend fun drawPage(page: Int, width: Int, height: Int, zoom: Zoom, find: String?): Bitmap? = null
    override fun closeFile() = Unit
}

/** The chapter of a comic that [place] is in. When that is gone, as after its file was renamed, the one as far through the comic. */
internal fun chapterAt(place: Locator, chapters: List<ComicChapter>): Int {
    val named = chapters.indexOfFirst { it.name == place.title }
    if (named >= 0) return named
    return ((place.locations.totalProgression ?: 0.0) * chapters.size).toInt().coerceIn(chapters.indices)
}

/** Where the [place] in a comic of one file is, once that is [chapter] of a larger one. */
internal fun inChapter(place: Locator, chapter: ComicChapter): Locator = place.copy(
    title = chapter.name,
    locations = place.locations.copy(totalProgression = (chapter.index + (place.locations.totalProgression ?: 0.0)) / chapter.count),
)

/** What a page is called: with [chapter] in a comic that has them. */
internal fun pageName(page: Int, chapter: String?): String = listOfNotNull(chapter, "Page ${page + 1}").joinToString(" · ")

/** The comics among [files]: a folder with several comic files in it is one, with those as its chapters in reading order. */
internal fun <T> comicFolders(files: List<T>, nameOf: (T) -> String, folderOf: (T) -> Any): List<List<T>> = files
    .filter { nameOf(it).endsWith(".cbz", ignoreCase = true) }
    .groupBy(folderOf).values
    .filter { it.size > 1 }
    .map { chapters -> chapters.sortedWith { a, b -> compareNames(nameOf(a), nameOf(b)) } }

/** The files directly in the folder at [uri], and the folders. Nothing when it can't be read. */
internal fun filesIn(context: Context, uri: Uri): Pair<List<FoundFile>, List<Uri>> {
    val files = mutableListOf<FoundFile>()
    val folders = mutableListOf<Uri>()
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getDocumentId(uri))
    val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE, Document.COLUMN_DISPLAY_NAME)
    runCatching { context.contentResolver.query(children, columns, null, null, null) }.getOrNull()?.use { row ->
        while (row.moveToNext()) {
            val file = DocumentsContract.buildDocumentUriUsingTree(uri, row.getString(0))
            val type = row.getString(1)
            val name = row.getString(2).orEmpty()
            if (type == Document.MIME_TYPE_DIR) folders += file else if (type in BOOK_TYPES || isBookName(name)) files += FoundFile(file, name, uri)
        }
    }
    return files to folders
}

/** The chapters of the comic in the folder at [uri], which may have gained some since it was added. */
internal fun chaptersIn(context: Context, uri: Uri): List<FoundFile> = filesIn(context, uri).first
    .filter { it.name.endsWith(".cbz", ignoreCase = true) }
    .sortedWith { a, b -> compareNames(a.name, b.name) }

/** The [rows] rows from [top] on of the picture of [page], shown as one piece, [height] high, of a webtoon. */
internal data class Strip(val page: Int, val top: Int, val rows: Int, val height: Int)

/**
 * The pages of a webtoon [width] wide, cut into pieces at most about as high as the [screen], as a
 * page can be too tall to draw at once. [sizes] are those of its pictures. One without a size,
 * which can't be drawn, is a piece of no rows, and so is one that is no more than a line.
 */
internal fun strips(sizes: List<Pair<Int, Int>?>, width: Int, screen: Int): List<Strip> = sizes.flatMapIndexed { page, size ->
    if (size == null || size.second / size.first > MAX_TALL) return@flatMapIndexed listOf(Strip(page, 0, 0, width))
    val (wide, high) = size
    val scale = width / wide.toFloat()
    // Whole blocks of 8 rows, so pieces made smaller still fit together.
    val rows = ((screen / scale).toInt() / 8 * 8).coerceAtLeast(8)
    (0 until high step rows).map { top ->
        val bottom = minOf(top + rows, high)
        Strip(page, top, bottom - top, ((bottom * scale).toInt() - (top * scale).toInt()).coerceAtLeast(1))
    }
}

/** How many times as high as wide a page can be. More would make pieces without end. */
private const val MAX_TALL = 1000

/** The piece of [strips] that is [within] the way, from 0 to 1, through [page], and how far into that piece it is. */
internal fun stripAt(strips: List<Strip>, page: Int, within: Double): Pair<Int, Int> {
    val first = strips.indexOfFirst { it.page == page }.coerceAtLeast(0)
    val pieces = strips.drop(first).takeWhile { it.page == page }
    var left = (pieces.sumOf { it.height } * within).toInt()
    pieces.forEachIndexed { i, piece ->
        if (left < piece.height) return first + i to left
        left -= piece.height
    }
    return first to 0
}

/** The page at [offset] into the piece at [index] of [strips], and how far through that page it is, from 0 to 1. */
internal fun placeAt(strips: List<Strip>, index: Int, offset: Int): Pair<Int, Double> {
    val page = strips[index].page
    val pieces = strips.withIndex().filter { it.value.page == page }
    val above = pieces.filter { it.index < index }.sumOf { it.value.height } + offset
    return page to above.toDouble() / pieces.sumOf { it.value.height }
}
