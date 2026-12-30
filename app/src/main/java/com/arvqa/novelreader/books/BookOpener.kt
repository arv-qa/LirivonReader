package com.arvqa.novelreader.books

import android.content.Context
import android.net.Uri
import com.arvqa.novelreader.books.convert.ConvertException
import com.arvqa.novelreader.books.convert.LockedException
import com.arvqa.novelreader.books.convert.MAX_TEXT_BYTES
import com.arvqa.novelreader.books.convert.MobiFile
import com.arvqa.novelreader.books.convert.convertFb2
import com.arvqa.novelreader.books.convert.convertKfx
import com.arvqa.novelreader.books.convert.convertMobi
import com.arvqa.novelreader.books.convert.isKfx
import com.arvqa.novelreader.books.convert.writeEpub
import com.arvqa.novelreader.feedback.SessionLog
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Manifest
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.contentProtectionServiceFactory
import org.readium.r2.shared.publication.services.positionsByReadingOrder
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.asset.Asset
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.asset.ContainerAsset
import org.readium.r2.shared.util.data.CompositeContainer
import org.readium.r2.shared.util.data.Container
import org.readium.r2.shared.util.FileExtension
import org.readium.r2.shared.util.format.Format
import org.readium.r2.shared.util.format.FormatSpecification
import org.readium.r2.shared.util.format.Specification
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.HttpClient
import org.readium.r2.shared.util.http.HttpError
import org.readium.r2.shared.util.http.HttpRequest
import org.readium.r2.shared.util.http.HttpStreamResponse
import org.readium.r2.shared.util.http.HttpTry
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.shared.util.resource.Resource
import org.readium.r2.shared.util.resource.TransformingContainer
import org.readium.r2.shared.util.resource.map
import org.readium.r2.shared.util.toAbsoluteUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.epub.EpubParser

sealed interface OpenResult {
    class Opened(val book: Publication) : OpenResult

    /** A book of pictures of pages. */
    class Pages(val book: PageBook) : OpenResult

    /** A comic with a file for each chapter. */
    class Chapters(val comic: ComicFolder) : OpenResult

    /** A password is needed, or the one given is wrong. */
    data object NeedsPassword : OpenResult

    /** The book can't be read. [reason] tells the reader why. */
    class Failed(val reason: String) : OpenResult
}

/** The kinds of file that Books reads. */
private enum class BookKind { Epub, Kindle, Kfx, FictionBook, Pdf, Comic }

/**
 * Opens the book at [uri] by what the file holds, whatever its name. Kindle, KFX, MOBI and FB2 books
 * are read from an EPUB made of them, which is kept as [converted]. [password] is for a PDF.
 * A file that says it is copy-protected opens only when [mayOpenProtected] agrees. Its text shows
 * if it isn't locked; the protection itself is left alone. Close the book when done with it.
 */
suspend fun openBook(
    context: Context,
    uri: Uri,
    converted: File,
    password: String? = null,
    mayOpenProtected: suspend () -> Boolean = { true },
): OpenResult = withContext(Dispatchers.IO) {
    val start = try {
        context.contentResolver.openInputStream(uri)!!.use { firstBytes(it, 1024) }
    } catch (e: Exception) {
        // Another app reads the file for us, and may fail in any way.
        return@withContext OpenResult.Failed("This file can't be read")
    }
    val zip = if (start.startsWith("PK")) zipAt(context, uri) else null
    val kind = when {
        zip != null -> kindOf(zip.entries).also { if (it != BookKind.Comic) zip.close() }
        start.contains("%PDF-") -> BookKind.Pdf
        start.startsWith("BOOKMOBI", 60) -> BookKind.Kindle
        isKfx(start) -> BookKind.Kfx
        start.contains("<FictionBook") -> BookKind.FictionBook
        else -> null
    }
    when (kind) {
        null -> OpenResult.Failed(refusal(start))
        BookKind.Epub -> openEpub(context, uri, mayOpenProtected)
        BookKind.Pdf -> openPdf(context, uri, password)
        BookKind.Comic -> OpenResult.Pages(ComicBook(zip!!, comicPages(zip.entries)))
        BookKind.Kindle, BookKind.Kfx, BookKind.FictionBook -> {
            if (!converted.exists()) convert(context, uri, kind, converted, mayOpenProtected)?.let { return@withContext OpenResult.Failed(it) }
            openEpub(context, Uri.fromFile(converted), mayOpenProtected)
        }
    }
}

/** Whether the file at [uri] is a comic, or null when it can't be read. */
internal suspend fun isComic(context: Context, uri: Uri): Boolean? = withContext(Dispatchers.IO) {
    // Another app reads the file for us, and may fail in any way.
    runCatching {
        if (context.contentResolver.openInputStream(uri)!!.use { firstBytes(it, 2) } != "PK") return@runCatching false
        val zip = zipAt(context, uri) ?: return@runCatching null
        val kind = kindOf(zip.entries)
        zip.close()
        kind == BookKind.Comic
    }.getOrNull()
}

/** The comic in the file at [uri], or null when there is none that can be read. */
internal suspend fun comicAt(context: Context, uri: Uri): ComicBook? = withContext(Dispatchers.IO) {
    runCatching {
        val zip = zipAt(context, uri) ?: return@runCatching null
        val pictures = comicPages(zip.entries)
        if (pictures.isNotEmpty()) return@runCatching ComicBook(zip, pictures)
        zip.close()
        null
    }.getOrNull()
}

private const val NOT_CHOSEN = "You chose not to add it"
private const val DAMAGED = "This book is damaged and can't be opened"
private const val LOCKED = "Its text is locked with copy protection, so it can't be shown here"

/** Why a file that is no known kind of book, and starts with [start], can't be opened. */
private fun refusal(start: String) = when {
    ADOBE_TICKET in start -> "This is an Adobe ticket (.acsm) for downloading a copy-protected book, not the book itself, so there is nothing in it to read"
    start.startsWith("Rar!") -> "This is a CBR comic. Only CBZ comics can be opened"
    else -> "This isn't a kind of book that can be opened here"
}

private fun kindOf(files: Collection<Url>): BookKind? {
    val names = files.map { it.toString() }
    return when {
        "META-INF/container.xml" in names || "mimetype" in names -> BookKind.Epub
        names.any { it.endsWith(".fb2", ignoreCase = true) } -> BookKind.FictionBook
        comicPages(files).isNotEmpty() -> BookKind.Comic
        else -> null
    }
}

/** The files in the ZIP file at [uri], or null when it can't be read. */
private suspend fun zipAt(context: Context, uri: Uri): Container<Resource>? {
    val format = Format(FormatSpecification(Specification.Zip), MediaType.ZIP, FileExtension("zip"))
    return (AssetRetriever(context.contentResolver, NoInternet).retrieve(uri.toAbsoluteUrl() ?: return null, format).getOrNull() as? ContainerAsset)?.container
}

/** The first [length] bytes of [file], or all of a shorter one, as one character each. */
private fun firstBytes(file: InputStream, length: Int): String {
    val bytes = ByteArray(length)
    var size = 0
    while (size < length) size += file.read(bytes, size, length - size).takeIf { it > 0 } ?: break
    return String(bytes, 0, size, Charsets.ISO_8859_1)
}

/** Makes an EPUB at [to] of the [kind] of book at [uri]. Null once it is there, or why it can't be. */
private suspend fun convert(context: Context, uri: Uri, kind: BookKind, to: File, mayOpenProtected: suspend () -> Boolean): String? {
    to.parentFile?.mkdirs()
    // Written beside it first, so a half-made file is never opened.
    val made = File.createTempFile("making", null, to.parentFile)
    val copy = File.createTempFile("reading", null, to.parentFile)
    return try {
        context.contentResolver.openInputStream(uri)!!.use { from -> copy.outputStream().use { from.copyTo(it) } }
        // A protected KFX book is always locked, so there is nothing to ask about one.
        if (kind == BookKind.Kindle && RandomAccessFile(copy, "r").use { MobiFile(it).encrypted } && !mayOpenProtected()) return NOT_CHOSEN
        when (kind) {
            BookKind.Kindle -> RandomAccessFile(copy, "r").use { writeEpub(convertMobi(it), made.outputStream()) }
            BookKind.Kfx -> RandomAccessFile(copy, "r").use { writeEpub(convertKfx(it), made.outputStream()) }
            else -> writeEpub(convertFb2(unzipped(copy)), made.outputStream())
        }
        if (made.renameTo(to)) null else "There is no room for it on the phone"
    } catch (e: LockedException) {
        LOCKED
    } catch (e: ConvertException) {
        e.message
    } catch (e: IOException) {
        SessionLog.log("Book: ${e.javaClass.simpleName} while converting", e)
        if (e is EOFException) DAMAGED else "This file can't be read"
    } catch (e: RuntimeException) {
        SessionLog.log("Book: ${e.javaClass.simpleName} while converting", e)
        DAMAGED
    } catch (e: StackOverflowError) {
        // Its parts are nested without end.
        DAMAGED
    } catch (e: OutOfMemoryError) {
        "This book is too large"
    } finally {
        made.delete()
        copy.delete()
    }
}

/** An FB2 [file], or the one in a ZIP file, which is how they are often shared. */
private fun unzipped(file: File): InputStream {
    if (file.inputStream().use { firstBytes(it, 2) } != "PK") return checkedSize(file.inputStream())
    val zip = ZipInputStream(file.inputStream())
    while (true) {
        val entry = zip.nextEntry ?: throw ConvertException(DAMAGED)
        if (entry.name.endsWith(".fb2", ignoreCase = true)) return checkedSize(zip)
    }
}

/** [from] all in memory, unless it is too large for that. */
private fun checkedSize(from: InputStream): InputStream {
    val all = ByteArrayOutputStream()
    from.use {
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = it.read(buffer)
            if (read < 0) break
            all.write(buffer, 0, read)
            if (all.size() > MAX_TEXT_BYTES) throw ConvertException("This book is too large")
        }
    }
    return all.toByteArray().inputStream()
}

/**
 * Opens the EPUB at [uri] where it is, without copying it. Its pages are cleaned with
 * [withoutScripts] as they are read, and nothing in it can load from the internet.
 */
private suspend fun openEpub(context: Context, uri: Uri, mayOpenProtected: suspend () -> Boolean): OpenResult {
    val url = uri.toAbsoluteUrl() ?: return OpenResult.Failed("This file can't be opened")
    val asset = AssetRetriever(context.contentResolver, NoInternet).retrieve(url).getOrElse {
        return OpenResult.Failed(
            if (it is AssetRetriever.RetrieveUrlError.FormatNotSupported) "This isn't an EPUB file" else "This file can't be read",
        )
    }
    if (asset is ContainerAsset && unpackedSize(asset.container) > MAX_UNPACKED_BYTES) {
        asset.close()
        return OpenResult.Failed("This book is too large")
    }
    var protected = false
    var prepared = false
    val opened = try {
        PublicationOpener(EpubParser(NoInternet)).open(asset, allowUserInteraction = false, onCreatePublication = {
            // Readium 3.4.0 calls this twice.
            if (prepared) return@open
            prepared = true
            // Readium shows no page of a protected book, even one whose text isn't locked, so that is checked below.
            protected = servicesBuilder.contentProtectionServiceFactory != null
            servicesBuilder.contentProtectionServiceFactory = null
            val typeOf = typesIn(manifest)
            container = CompositeContainer(FontFiles(context), TransformingContainer(container) { href, resource -> cleaned(typeOf(href), href, resource) })
        })
    } catch (e: StackOverflowError) {
        // Its contents are nested without end.
        asset.close()
        return OpenResult.Failed(DAMAGED)
    }
    val book = opened.getOrElse {
        asset.close()
        return OpenResult.Failed(if (it is PublicationOpener.OpenError.FormatNotSupported) "This isn't an EPUB file" else DAMAGED)
    }
    val reason = when {
        book.readingOrder.isEmpty() -> "This book has no pages"
        protected && !mayOpenProtected() -> NOT_CHOSEN
        protected && isLocked(asset) -> LOCKED
        else -> null
    }
    if (reason != null) {
        book.close()
        return OpenResult.Failed(reason)
    }
    // Counted here because the page view would otherwise count them on the main thread.
    book.positionsByReadingOrder()
    return OpenResult.Opened(book)
}

/** The series that [book] says it is in, if any. */
internal fun seriesOf(book: Publication): Series? =
    book.metadata.belongsToSeries.firstOrNull { it.name.isNotBlank() }?.let { Series(it.name.trim(), it.position) }

/** The series that the EPUB at [uri] is in, as a list of one or none, or null when the file can't be read. Quicker than [openBook], as no page is looked at. */
internal suspend fun seriesAt(context: Context, uri: Uri): List<Series>? = withContext(Dispatchers.IO) {
    // Another app reads the file for us, and may fail in any way.
    if (runCatching { context.contentResolver.openInputStream(uri)!!.close() }.isFailure) return@withContext null
    runCatching {
        val asset = AssetRetriever(context.contentResolver, NoInternet).retrieve(uri.toAbsoluteUrl()!!).getOrNull() ?: return@runCatching null
        val book = PublicationOpener(EpubParser(NoInternet)).open(asset, allowUserInteraction = false).getOrNull()
        if (book == null) asset.close()
        book?.let { opened -> seriesOf(opened).also { opened.close() } }
    }.getOrNull().let(::listOfNotNull)
}

/** Whether any page of a protected book holds something other than markup, as locked ones do. */
private suspend fun isLocked(asset: Asset): Boolean = asset is ContainerAsset && asset.container.entries
    .filter { it.extension?.value?.lowercase() in setOf("xhtml", "html", "htm") }
    .any { page -> asset.container[page]?.read()?.getOrNull()?.let { !startsLikeMarkup(it) } ?: true }

private suspend fun unpackedSize(files: Container<Resource>): Long =
    files.entries.sumOf { files[it]?.length()?.getOrNull() ?: 0 }

/**
 * Tells the type of a file by the [manifest], as its linkWithHref does. That one goes through the
 * whole list for each file, which takes seconds in a book with thousands, so here the list is gone through once.
 */
private fun typesIn(manifest: Manifest): (Url) -> MediaType? {
    val links = HashMap<Url, Link>()
    fun add(more: List<Link>): Unit = more.forEach {
        links.putIfAbsent(it.url().normalize(), it)
        add(it.alternates)
        add(it.children)
    }
    add(manifest.readingOrder)
    add(manifest.resources)
    add(manifest.links)
    return { href ->
        val url = href.normalize()
        (links[url] ?: links[url.removeFragment()] ?: links[url.removeFragment().removeQuery()])?.mediaType
    }
}

/** [resource] with its scripts removed when it is a page, by its [type] in the book. */
private fun cleaned(type: MediaType?, href: Url, resource: Resource): Resource {
    val html = type?.matches(MediaType.HTML) == true || (type == null && href.extension?.value?.lowercase() in setOf("html", "htm"))
    // XML can hold scripts under any XML type. A file of another type is checked by its content, as a browser does when it doesn't know the type.
    val xml = type != null && type.subtype.contains("xml", ignoreCase = true)
    if (type != null && !html && !xml && (type.type in NOT_PAGES || type.matches(MediaType.CSS))) return resource
    return resource.map { bytes ->
        Try.success(if (html || xml || startsLikeMarkup(bytes)) withoutScripts(bytes, xml = !html) else bytes)
    }
}

/** The kinds of file that a browser never takes for a page. */
private val NOT_PAGES = setOf("image", "audio", "video", "font")

/** Whether [bytes] start with "<", after any byte order mark, white space and UTF-16 zero bytes. */
internal fun startsLikeMarkup(bytes: ByteArray): Boolean {
    val skipped = setOf(0x00, 0xEF, 0xBB, 0xBF, 0xFE, 0xFF, 0x20, 0x09, 0x0A, 0x0C, 0x0D)
    return bytes.asSequence().take(1024).map { it.toInt() and 0xFF }.firstOrNull { it !in skipped } == '<'.code
}

/** Readium asks for a way to load the parts a book keeps on the internet. Those stay out. */
private object NoInternet : HttpClient {
    override suspend fun stream(request: HttpRequest): HttpTry<HttpStreamResponse> =
        Try.failure(HttpError.IO(IOException("Books don't load from the internet")))
}
