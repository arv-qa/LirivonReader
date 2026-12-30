package com.arvqa.novelreader.books.convert

import com.arvqa.novelreader.books.convert.ConvertedBook.BookFile
import com.arvqa.novelreader.books.convert.ConvertedBook.Heading
import com.arvqa.novelreader.books.convert.ConvertedBook.Page
import java.io.InputStream
import java.util.Base64
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser

/** Reads the FictionBook (FB2) file [from]. */
internal fun convertFb2(from: InputStream): ConvertedBook {
    // Its encoding is in the file.
    val book = Jsoup.parse(from, null, "", Parser.xmlParser()).selectFirst("FictionBook") ?: throw ConvertException("This book is damaged and can't be opened")
    return Fb2(book).convert()
}

private class Fb2(private val book: Element) {
    private val files = mutableListOf<BookFile>()

    /** The file of each picture, by its id. */
    private val pictures = mutableMapOf<String, String>()

    /** The pages, each the elements it shows. */
    private val pages = mutableListOf<List<Element>>()
    private val contents = mutableListOf<Heading>()

    /** The address of each id. */
    private val addressOf = mutableMapOf<String, String>()

    fun convert(): ConvertedBook {
        book.children().filter { it.tagName() == "binary" }.forEachIndexed { i, binary ->
            val type = binary.attr("content-type").takeIf { it.startsWith("image/") } ?: return@forEachIndexed
            val name = "picture$i." + if (type.endsWith("png")) "png" else "jpg"
            pictures[binary.id()] = name
            files += BookFile(name, type) { runCatching { Base64.getMimeDecoder().decode(binary.wholeText()) }.getOrDefault(ByteArray(0)) }
        }
        val about = book.selectFirst("description > title-info")
        val cover = about?.selectFirst("coverpage > image")?.let(::pictureOf)
        about?.selectFirst("coverpage")?.takeIf { cover != null }?.let { addPage(listOf(it)) }
        about?.selectFirst("annotation")?.let { addPage(listOf(it)) }
        book.children().filter { it.tagName() == "body" }.forEachIndexed { i, body ->
            // Notes are short, so all of them share a page. They are reached by links.
            if (i > 0 && body.hasAttr("name")) addPage(listOf(body)) else addSections(body, 0)
        }
        if (pages.isEmpty()) throw ConvertException("This book has no pages")
        return ConvertedBook(
            title = about?.selectFirst("book-title")?.text()?.ifBlank { null },
            authors = about?.children().orEmpty().filter { it.tagName() == "author" }.map(::nameOf).filter { it.isNotEmpty() },
            language = about?.selectFirst("lang")?.text()?.ifBlank { null },
            pages = pages.mapIndexed { i, elements -> Page(nameOf(i)) { pageWith(elements) } },
            contents = contents,
            files = files,
            cover = cover,
        )
    }

    /** Gives [section] a page, and each section in it another. */
    private fun addSections(section: Element, depth: Int) {
        val (inner, own) = section.children().partition { it.tagName() == "section" }
        if (own.isNotEmpty()) {
            own.firstOrNull { it.tagName() == "title" }?.let { title -> contents += Heading(title.children().joinToString(" ") { it.text() }.trim(), nameOf(pages.size), depth) }
            if (section.id().isNotEmpty()) addressOf[section.id()] = nameOf(pages.size)
            addPage(own)
        } else if (section.id().isNotEmpty()) {
            addressOf[section.id()] = nameOf(pages.size)
        }
        inner.forEach { addSections(it, if (own.isEmpty()) depth else depth + 1) }
    }

    private fun addPage(elements: List<Element>) {
        elements.flatMap { it.allElements }.forEach { if (it.id().isNotEmpty()) addressOf.putIfAbsent(it.id(), nameOf(pages.size) + "#" + it.id()) }
        pages += elements
    }

    private fun nameOf(page: Int) = "part$page.xhtml"

    private fun nameOf(author: Element): String =
        listOf("first-name", "middle-name", "last-name").mapNotNull { author.selectFirst(it)?.text() }.joinToString(" ").trim()
            .ifEmpty { author.selectFirst("nickname")?.text().orEmpty() }

    private fun pageWith(elements: List<Element>) = buildString {
        append("""<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title></title></head><body>""")
        elements.forEach { write(it) }
        append("</body></html>")
    }

    /** The picture that the image element [image] shows, or null when the book lacks it. */
    private fun pictureOf(image: Element): String? = pictures[linkOf(image).removePrefix("#")]

    /** The link of [element], whose attribute has a prefix that each book chooses. */
    private fun linkOf(element: Element): String = element.attributes().firstOrNull { it.key.substringAfter(':') == "href" }?.value.orEmpty()

    private fun StringBuilder.write(element: Element) {
        val tag = when (element.tagName()) {
            "p", "v", "text-author", "date" -> "p"
            "title" -> "h2"
            "subtitle" -> "h3"
            "emphasis" -> "em"
            "strikethrough" -> "s"
            "strong", "sub", "sup", "code", "table", "tr", "td", "th" -> element.tagName()
            "cite", "epigraph", "annotation" -> "blockquote"
            "style" -> "span"
            "a" -> "a"
            "empty-line" -> return Unit.also { append("<p>\u00A0</p>") }
            "image" -> {
                pictureOf(element)?.let { append("""<img src="$it" alt="${escaped(element.attr("alt"))}"/>""") }
                return
            }
            else -> "div"
        }
        append("<$tag")
        if (element.id().isNotEmpty()) append(""" id="${escaped(element.id())}"""")
        if (tag == "a") {
            val link = linkOf(element)
            append(""" href="${escaped(if (link.startsWith("#")) addressOf[link.drop(1)].orEmpty() else link)}"""")
            if (element.attr("type") == "note") append(""" epub:type="noteref"""")
        }
        listOf("colspan", "rowspan").filter(element::hasAttr).forEach { append(""" $it="${escaped(element.attr(it))}"""") }
        append(">")
        val lines = element.tagName() == "title"
        element.childNodes().forEach { child ->
            when {
                child is TextNode -> append(escaped(child.wholeText))
                child !is Element -> Unit
                // A heading's lines, as it can't hold paragraphs.
                lines && child.tagName() == "p" -> {
                    if (child.previousElementSibling() != null) append("<br/>")
                    child.childNodes().forEach { if (it is TextNode) append(escaped(it.wholeText)) else if (it is Element) write(it) }
                }
                lines && child.tagName() == "empty-line" -> Unit
                else -> write(child)
            }
        }
        append("</$tag>")
    }
}
