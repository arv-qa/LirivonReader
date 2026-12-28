package com.arvqa.novelreader.books.convert

import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.jsoup.nodes.Document
import org.jsoup.nodes.Entities

/** Text longer than this, unpacked, is refused, as it has to fit in memory. */
internal const val MAX_TEXT_BYTES = 64 * 1024 * 1024

/** The book can't be converted. The message tells the reader why. */
class ConvertException(message: String) : Exception(message)

/**
 * What a converted book holds. [pages] are its chapters in order, and [files] the pictures,
 * fonts and style sheets they use; [cover] names one of them.
 */
internal class ConvertedBook(
    val title: String?,
    val authors: List<String>,
    val language: String?,
    val pages: List<Page>,
    val contents: List<Heading>,
    val files: List<BookFile>,
    val cover: String?,
    val rightToLeft: Boolean = false,
    val fixedLayout: Boolean = false,
) {
    /** A chapter as well-formed XHTML. */
    class Page(val name: String, val content: () -> String)

    /** A line of the table of contents. [depth] is how deep it is nested, from 0. */
    class Heading(val title: String, val address: String, val depth: Int)

    /** [content] is read only when it is written, so the book's pictures aren't all in memory at once. */
    class BookFile(val name: String, val type: String, val content: () -> ByteArray)
}

/** Writes [book] as an EPUB. */
internal fun writeEpub(book: ConvertedBook, to: OutputStream) = ZipOutputStream(to).use { zip ->
    fun add(name: String, content: ByteArray) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content)
        zip.closeEntry()
    }
    // The type comes first and is not compressed, which is how an EPUB is recognised.
    val type = "application/epub+zip".toByteArray()
    zip.putNextEntry(
        ZipEntry("mimetype").apply {
            method = ZipEntry.STORED
            size = type.size.toLong()
            crc = CRC32().apply { update(type) }.value
        },
    )
    zip.write(type)
    zip.closeEntry()
    add(
        "META-INF/container.xml",
        """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""".toByteArray(),
    )
    add("book.opf", packageOf(book).toByteArray())
    add("contents.xhtml", contentsPage(book.contents).toByteArray())
    book.pages.forEach { add(it.name, it.content().toByteArray()) }
    book.files.forEach { add(it.name, it.content()) }
}

private fun packageOf(book: ConvertedBook) = buildString {
    append("""<?xml version="1.0" encoding="utf-8"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">""")
    append("""<metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">converted</dc:identifier>""")
    append("<dc:title>${escaped(book.title.orEmpty())}</dc:title><dc:language>${escaped(book.language ?: "und")}</dc:language>")
    book.authors.forEach { append("<dc:creator>${escaped(it)}</dc:creator>") }
    if (book.fixedLayout) append("""<meta property="rendition:layout">pre-paginated</meta>""")
    append("""</metadata><manifest><item id="contents" href="contents.xhtml" media-type="application/xhtml+xml" properties="nav"/>""")
    book.pages.forEachIndexed { i, page -> append("""<item id="p$i" href="${page.name}" media-type="application/xhtml+xml"/>""") }
    book.files.forEachIndexed { i, file ->
        append("""<item id="f$i" href="${file.name}" media-type="${escaped(file.type)}"${if (file.name == book.cover) " properties=\"cover-image\"" else ""}/>""")
    }
    append("</manifest><spine${if (book.rightToLeft) " page-progression-direction=\"rtl\"" else ""}>")
    book.pages.indices.forEach { append("""<itemref idref="p$it"/>""") }
    append("</spine></package>")
}

private fun contentsPage(contents: List<ConvertedBook.Heading>) = buildString {
    append("""<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>Contents</title></head><body><nav epub:type="toc">""")
    var depth = -1
    contents.forEach { heading ->
        // A heading can go only one deeper than the one before it.
        val to = heading.depth.coerceIn(0, depth + 1)
        if (to > depth) append("<ol>") else append("</li>" + "</ol></li>".repeat(depth - to))
        depth = to
        append("""<li><a href="${escaped(heading.address)}">${escaped(heading.title)}</a>""")
    }
    if (depth >= 0) append("</li></ol>" + "</li></ol>".repeat(depth))
    append("</nav></body></html>")
}

/** [text] for XML, without the control characters it can't have, or HTML's own names such as &nbsp;, which it doesn't know. */
internal fun escaped(text: String): String =
    Entities.escape(text.filter { it >= ' ' || it in "\t\n\r" }, Document.OutputSettings().escapeMode(Entities.EscapeMode.xhtml)).replace("\"", "&quot;")

/** The type of the picture or font in [start], its first bytes, with its file name ending, or null for another kind. */
internal fun typeOf(start: ByteArray): Pair<String, String>? {
    val text = String(start, 0, minOf(start.size, 16), Charsets.ISO_8859_1)
    return when {
        text.startsWith("\u00FF\u00D8") -> "image/jpeg" to "jpg"
        text.startsWith("\u0089PNG") -> "image/png" to "png"
        text.startsWith("GIF8") -> "image/gif" to "gif"
        text.startsWith("BM") -> "image/bmp" to "bmp"
        text.startsWith("RIFF") && text.startsWith("WEBP", 8) -> "image/webp" to "webp"
        text.startsWith("\u0000\u0001\u0000\u0000") || text.startsWith("true") -> "font/ttf" to "ttf"
        text.startsWith("OTTO") -> "font/otf" to "otf"
        text.startsWith("wOFF") -> "font/woff" to "woff"
        else -> null
    }
}
