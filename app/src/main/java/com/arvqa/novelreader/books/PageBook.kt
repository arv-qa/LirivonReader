package com.arvqa.novelreader.books

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.graphics.pdf.RenderParams
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import androidx.annotation.RequiresApi
import androidx.compose.ui.unit.IntSize
import java.io.IOException
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.data.Container
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.shared.util.resource.Resource

/** How much larger than the screen a page is shown, and where its top left corner is then. */
data class Zoom(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f)

/**
 * A book whose pages are pictures: a PDF or a comic. Without [hasText] its words can't be
 * searched or read aloud.
 */
abstract class PageBook(val pageCount: Int, val hasText: Boolean) {
    /** Only one page can be worked on at a time. */
    private val using = Mutex()
    private var closed = false

    /** [page] in the middle of a picture [width] by [height], with [zoom], and with the [find] words marked. Null when it can't be drawn. */
    suspend fun draw(page: Int, width: Int, height: Int, zoom: Zoom = Zoom(), find: String? = null): Bitmap? = withContext(Dispatchers.IO) {
        locked { drawPage(page, width, height, zoom, find) }
    }

    /** The text on [page], or nothing when it has none, as a scanned page. */
    suspend fun text(page: Int): String = withContext(Dispatchers.IO) { if (hasText) locked { textOn(page) }.orEmpty() else "" }

    /** Closes the book once the page being worked on is done, without waiting for it here. */
    fun close() {
        thread {
            runBlocking {
                using.withLock {
                    closed = true
                    closeFile()
                }
            }
        }
    }

    private suspend fun <T> locked(work: suspend () -> T): T? = using.withLock {
        // A damaged page can fail in any way. The others still show.
        if (closed) null else try {
            work()
        } catch (e: IOException) {
            null
        } catch (e: RuntimeException) {
            null
        } catch (e: OutOfMemoryError) {
            null // A picture too large for this phone.
        }
    }

    /** How large the picture of [page] is, or null when it can't be drawn. Only comics know. */
    suspend fun size(page: Int): IntSize? = withContext(Dispatchers.IO) { locked { sizeOf(page) } }

    /** [rows] rows of the picture of [page] from the row [top] on, at least [width] wide if the picture is. Null when they can't be drawn. */
    suspend fun strip(page: Int, top: Int, rows: Int, width: Int): Bitmap? = withContext(Dispatchers.IO) { locked { stripOf(page, top, rows, width) } }

    protected open suspend fun sizeOf(page: Int): IntSize? = null
    protected open suspend fun stripOf(page: Int, top: Int, rows: Int, width: Int): Bitmap? = null
    protected abstract suspend fun drawPage(page: Int, width: Int, height: Int, zoom: Zoom, find: String?): Bitmap?
    protected open suspend fun textOn(page: Int): String = ""
    protected abstract fun closeFile()
}

/** How a page [width] by [height] is drawn as large as fits in [toWidth] by [toHeight], in the middle, with [zoom]. */
private fun fit(width: Int, height: Int, toWidth: Int, toHeight: Int, zoom: Zoom): Matrix {
    val scale = minOf(toWidth / width.toFloat(), toHeight / height.toFloat())
    return Matrix().apply {
        setScale(scale, scale)
        postTranslate((toWidth - width * scale) / 2, (toHeight - height * scale) / 2)
        postScale(zoom.scale, zoom.scale)
        postTranslate(zoom.x, zoom.y)
    }
}

/** A PDF, drawn by Android. How much Android can do with one depends on the phone: see [READS_PDF_TEXT]. */
private class PdfBook(private val file: PdfFile) : PageBook(file.pageCount, file.hasText) {
    private val found = Paint().apply { color = 0x66E65100 }

    override suspend fun drawPage(page: Int, width: Int, height: Int, zoom: Zoom, find: String?): Bitmap = file.open(page).use {
        val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        // Pages have no colour of their own where nothing is printed.
        picture.eraseColor(Color.WHITE)
        val place = fit(it.width, it.height, width, height, zoom)
        it.draw(picture, place)
        if (find != null) {
            val canvas = Canvas(picture)
            canvas.setMatrix(place)
            it.find(find).forEach { area -> canvas.drawRect(area, found) }
        }
        picture
    }

    override suspend fun textOn(page: Int): String = file.open(page).use { it.text() }

    override fun closeFile() = file.close()
}

/** An open PDF. Android has different classes for it, by its version. */
private abstract class PdfFile(val pageCount: Int, val hasText: Boolean) : AutoCloseable {
    abstract fun open(page: Int): PdfPage
}

private abstract class PdfPage(val width: Int, val height: Int) : AutoCloseable {
    abstract fun draw(picture: Bitmap, place: Matrix)
    open fun text(): String = ""

    /** Where [words] are on the page. */
    open fun find(words: String): List<RectF> = emptyList()
}

/** Before Android 15, without the update of [PdfUpdated]: only draws. */
private class PdfBasic(private val pdf: PdfRenderer) : PdfFile(pdf.pageCount, hasText = false) {
    override fun open(page: Int): PdfPage {
        val open = pdf.openPage(page)
        return object : PdfPage(open.width, open.height) {
            override fun draw(picture: Bitmap, place: Matrix) = open.render(picture, null, place, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            override fun close() = open.close()
        }
    }

    override fun close() = pdf.close()
}

@RequiresApi(35)
private class PdfFull(private val pdf: PdfRenderer) : PdfFile(pdf.pageCount, hasText = true) {
    override fun open(page: Int): PdfPage {
        val open = pdf.openPage(page)
        return object : PdfPage(open.width, open.height) {
            override fun draw(picture: Bitmap, place: Matrix) = open.render(picture, null, place, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            override fun text() = open.textContents.joinToString("\n") { it.text }
            override fun find(words: String) = open.searchText(words).flatMap { it.bounds }
            override fun close() = open.close()
        }
    }

    override fun close() = pdf.close()
}

/** Android 12 to 14, when a system update has brought what Android 15 can do. */
@SuppressLint("NewApi") // Used only where READS_PDF_TEXT finds the update.
private class PdfUpdated(private val pdf: PdfRendererPreV) : PdfFile(pdf.pageCount, hasText = true) {
    override fun open(page: Int): PdfPage {
        val open = pdf.openPage(page)
        return object : PdfPage(open.width, open.height) {
            override fun draw(picture: Bitmap, place: Matrix) = open.render(picture, null, place, RenderParams.Builder(RenderParams.RENDER_MODE_FOR_DISPLAY).build())
            override fun text() = open.textContents.joinToString("\n") { it.text }
            override fun find(words: String) = open.searchText(words).flatMap { it.bounds }
            override fun close() = open.close()
        }
    }

    override fun close() = pdf.close()
}

/** Whether Android can read the text of a PDF here, and open one with a password. */
private val READS_PDF_TEXT get() = Build.VERSION.SDK_INT >= 35 ||
    Build.VERSION.SDK_INT >= 31 && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13

/** Opens the PDF at [uri], with [password] if it needs one. */
@SuppressLint("NewApi") // READS_PDF_TEXT is the check.
internal fun openPdf(context: Context, uri: Uri, password: String?): OpenResult {
    val file: ParcelFileDescriptor = try {
        context.contentResolver.openFileDescriptor(uri, "r")
    } catch (e: Exception) {
        null // Another app has the file, and may fail in any way.
    } ?: return OpenResult.Failed("This file can't be read")
    return try {
        val load by lazy { LoadParams.Builder().apply { password?.let(::setPassword) }.build() }
        val pdf = when {
            !READS_PDF_TEXT -> PdfBasic(PdfRenderer(file))
            Build.VERSION.SDK_INT >= 35 -> PdfFull(PdfRenderer(file, load))
            else -> PdfUpdated(PdfRendererPreV(file, load))
        }
        if (pdf.pageCount > 0) {
            OpenResult.Pages(PdfBook(pdf))
        } else {
            pdf.close()
            OpenResult.Failed("This book has no pages")
        }
    } catch (e: SecurityException) {
        file.close()
        if (READS_PDF_TEXT) OpenResult.NeedsPassword else OpenResult.Failed("This PDF has a password, and the Android version on this phone can't open those")
    } catch (e: IOException) {
        file.close()
        OpenResult.Failed("This book is damaged and can't be opened")
    } catch (e: RuntimeException) {
        // As for a file that another app only streams.
        file.close()
        OpenResult.Failed("This file can't be read from where it is. Copy it to the phone and add the copy")
    }
}

/** A comic (CBZ): a ZIP file of pictures, shown in the order of their names. */
internal class ComicBook(private val files: Container<Resource>, private val pictures: List<Url>) : PageBook(pictures.size, hasText = false) {
    /** The picture drawn last, as zooming draws it again. */
    private var last: Pair<Int, Bitmap>? = null

    /** The picture strips were last cut from, as the next is likely cut from it too. */
    private var cutting: Pair<Int, Strips>? = null

    override suspend fun drawPage(page: Int, width: Int, height: Int, zoom: Zoom, find: String?): Bitmap? {
        // Twice as wide as shown, to stay sharp when it is made larger.
        val source = last?.takeIf { it.first == page }?.second ?: files[pictures[page]]?.let { picture(it, width * 2) } ?: return null
        last = page to source
        val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        picture.eraseColor(Color.BLACK)
        Canvas(picture).drawBitmap(source, fit(source.width, source.height, width, height, zoom), Paint(Paint.FILTER_BITMAP_FLAG))
        return picture
    }

    override suspend fun sizeOf(page: Int): IntSize? = files[pictures[page]]?.let { pictureSize(it) }

    override suspend fun stripOf(page: Int, top: Int, rows: Int, width: Int): Bitmap? {
        val strips = cutting?.takeIf { it.first == page }?.second ?: files[pictures[page]]?.let { Strips.of(it, width) } ?: return null
        cutting = page to strips
        return strips.cut(top, rows, width)
    }

    override fun closeFile() = files.close()
}

/** The pictures among [files], in the order to read them. */
internal fun comicPages(files: Collection<Url>): List<Url> = files
    .filter { it.extension?.value?.lowercase() in PICTURES }
    // Macs add files of their own.
    .filterNot { file -> file.toString().let { it.contains("__MACOSX") || it.substringAfterLast('/').startsWith(".") } }
    .sortedWith { a, b -> compareNames(a.toString(), b.toString()) }

private val PICTURES = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")

/** Compares names with the numbers in them by their value, so page 10 comes after page 9. */
internal fun compareNames(a: String, b: String): Int {
    val parts = Regex("""\d+|\D+""")
    val left = parts.findAll(a.lowercase()).map { it.value }.toList()
    val right = parts.findAll(b.lowercase()).map { it.value }.toList()
    left.zip(right).forEach { (x, y) ->
        val order = if (x[0].isDigit() && y[0].isDigit()) compareValuesBy(x.trimStart('0'), y.trimStart('0'), { it.length }, { it }) else x.compareTo(y)
        if (order != 0) return order
    }
    return left.size - right.size
}

/**
 * The place in the book of [page], counted from 0, of [count], and [within] that page, from 0 to 1.
 * In a comic with a file for each chapter, the pages are those of [chapter].
 */
internal fun pagePlace(page: Int, count: Int, text: Locator.Text = Locator.Text(), chapter: ComicChapter? = null, within: Double = 0.0) = Locator(
    href = Url("page/${page + 1}")!!,
    mediaType = MediaType.PDF,
    title = chapter?.name,
    locations = Locator.Locations(
        progression = within,
        position = page + 1,
        totalProgression = when {
            chapter != null -> (chapter.index + (page + 1.0) / count) / chapter.count
            count < 2 -> 1.0
            else -> page.toDouble() / (count - 1)
        },
    ),
    text = text,
)

/** The page that [place] is on, counted from 0. */
internal fun pageAt(place: Locator): Int = (place.locations.position ?: 1) - 1

/**
 * The paragraphs in [text], which a PDF holds as the lines on the page. A line that doesn't
 * end a sentence goes on in the next, and a word cut by a hyphen is put together again.
 */
internal fun paragraphs(text: String): List<String> {
    val found = mutableListOf<String>()
    val open = StringBuilder()
    fun close() {
        if (open.isNotBlank()) found += open.toString().trim()
        open.clear()
    }
    text.lines().map { it.trim() }.forEach { line ->
        if (line.isEmpty()) return@forEach close()
        val cut = open.length > 1 && open.last() == '-' && open[open.length - 2].isLetter() && line[0].isLowerCase()
        if (cut) open.setLength(open.length - 1) else if (open.isNotEmpty()) open.append(' ')
        open.append(line)
        if (line.trimEnd('"', '”', '’', '\'', ')').lastOrNull() in SENTENCE_ENDS) close()
    }
    close()
    return found
}

private val SENTENCE_ENDS = setOf('.', '!', '?', '…', ':', '。', '！', '？')
