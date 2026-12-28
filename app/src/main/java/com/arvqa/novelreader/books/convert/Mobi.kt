package com.arvqa.novelreader.books.convert

import com.arvqa.novelreader.books.convert.ConvertedBook.BookFile
import com.arvqa.novelreader.books.convert.ConvertedBook.Heading
import com.arvqa.novelreader.books.convert.ConvertedBook.Page
import java.io.ByteArrayOutputStream
import java.io.RandomAccessFile
import org.jsoup.Jsoup
import org.jsoup.nodes.DataNode
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Entities
import org.jsoup.parser.Parser

/**
 * Reads the Kindle or MOBI file [from], which has to stay open until the book is written.
 * A book that says it is copy-protected is read too when its text isn't locked, and a
 * locked one ends in a [LockedException].
 */
internal fun convertMobi(from: RandomAccessFile): ConvertedBook {
    val file = MobiFile(from)
    val text = try {
        file.text()
    } catch (e: RuntimeException) {
        // Locked text can't be unpacked, or gives nonsense.
        throw if (file.encrypted) LockedException() else e
    }
    val start = text.latin1(0, minOf(text.size, 4096))
    if (file.encrypted && !start.contains("<html", ignoreCase = true)) throw LockedException()
    if (start.startsWith("%MOP")) throw ConvertException("This is a Kindle book made of fixed print pages, which can't be opened")
    return if (file.version >= 8) Kf8(file, text).convert() else Mobi6(file, text).convert()
}

/** The pictures, fonts and style sheets that a book's pages use, each given a file name when first asked for. */
private class MobiFiles(private val file: MobiFile) {
    val all = linkedMapOf<String, BookFile>()
    private val names = mutableMapOf<Int, String?>()

    /** The file name of the resource [number], from 0, or null when the book lacks it. */
    fun nameOf(number: Int): String? = names.getOrPut(number) {
        val (type, ending) = file.resource(number)?.let { runCatching { typeOf(it) }.getOrNull() } ?: return@getOrPut null
        "file$number.$ending".also { all[it] = BookFile(it, type) { file.resource(number)!! } }
    }
}

/** Where in [text] a link to [at] leads: [at] itself, or the start of the tag it is inside. */
private fun outsideTag(text: ByteArray, at: Int, from: Int): Int {
    var i = at
    if (i < text.size && text[i] == '<'.code.toByte()) return at
    while (--i >= from) {
        if (text[i] == '>'.code.toByte()) return at
        if (text[i] == '<'.code.toByte()) return i
    }
    return at
}

/** [text] with an anchor put in at each of [anchors], which are places in it with a name. */
private fun withAnchors(text: ByteArray, anchors: List<Pair<Int, String>>): ByteArray {
    val out = ByteArrayOutputStream(text.size + anchors.size * 32)
    var done = 0
    anchors.sortedBy { it.first }.forEach { (at, name) ->
        val to = at.coerceIn(done, text.size)
        out.write(text, done, to - done)
        out.write("""<a id="$name"></a>""".toByteArray())
        done = to
    }
    out.write(text, done, text.size - done)
    return out.toByteArray()
}

/** [page] as well-formed XHTML. */
private fun xhtml(page: Document): String {
    page.outputSettings().syntax(Document.OutputSettings.Syntax.xml).escapeMode(Entities.EscapeMode.xhtml).prettyPrint(false).charset(Charsets.UTF_8)
    page.selectFirst("html")?.apply {
        attr("xmlns", "http://www.w3.org/1999/xhtml")
        attr("xmlns:epub", "http://www.idpf.org/2007/ops")
        attr("xmlns:xlink", "http://www.w3.org/1999/xlink")
    }
    return page.outerHtml()
}

/** A book in the older format: one long HTML text, whose links are places in it. */
private class Mobi6(private val file: MobiFile, private val text: ByteArray) {
    private val files = MobiFiles(file)

    /** Where each page starts. */
    private val starts: List<Int>

    /** The places that links lead to. */
    private val targets = sortedSetOf<Int>()

    init {
        // As one character for each byte, so places in it are places in the text.
        val letters = text.latin1()
        val breaks = Regex("""<\s*(?:mbp:)?pagebreak[^>]*>""", RegexOption.IGNORE_CASE).findAll(letters).map { it.range.first }
        starts = (sequenceOf(0) + breaks + text.size).distinct().zipWithNext().flatMap { (from, to) -> pieces(letters, from, to) }.toList()
        Regex("""<[^<>]+\sfilepos\s*=\s*['"]?(\d+)""", RegexOption.IGNORE_CASE).findAll(letters).forEach { targets += it.groupValues[1].toIntOrNull() ?: 0 }
    }

    /** Cuts a very long page at its paragraphs, as it would be slow to show. */
    private fun pieces(letters: String, from: Int, to: Int): List<Int> {
        val cuts = mutableListOf(from)
        while (to - cuts.last() > LONG_PAGE) {
            val next = letters.indexOf("<p", cuts.last() + LONG_PAGE, ignoreCase = true)
            if (next !in 0 until to) break
            cuts += next
        }
        return cuts
    }

    fun convert(): ConvertedBook {
        val contents = contents()
        contents.forEach { targets += it.second }
        val pages = starts.mapIndexed { i, start ->
            val end = starts.getOrElse(i + 1) { text.size }
            Page(nameOf(i)) { page(start, end) }
        }.filterIndexed { i, _ -> hasContent(i) }.ifEmpty { throw ConvertException("This book has no pages") }
        // The pages name their pictures as they are made, so they are made once before the files are listed.
        for (page in pages) page.content()
        val cover = file.cover?.let(files::nameOf)
        return ConvertedBook(
            file.title, file.authors, file.language, pages,
            contents.map { (title, at) -> Heading(title, addressOf(at), 0) },
            files.all.values.toList(), cover,
        )
    }

    /** Pages that show nothing are left out, unless a link leads to them. */
    private fun hasContent(page: Int): Boolean {
        val end = starts.getOrElse(page + 1) { text.size }
        if (targets.subSet(starts[page], maxOf(end, starts[page])).isNotEmpty()) return true
        val shown = Jsoup.parse(String(text, starts[page], end - starts[page], file.charset)).body()
        return shown.hasText() || shown.selectFirst("img") != null
    }

    private fun nameOf(page: Int) = "part$page.xhtml"

    private fun addressOf(place: Int): String = nameOf(starts.indexOfLast { it <= place }.coerceAtLeast(0)) + "#at$place"

    /** The table of contents, from the file's own list or else from the links on its contents page, as titles and places. */
    private fun contents(): List<Pair<String, Int>> {
        val list = file.field(244).takeIf { it != NONE }?.let { index ->
            runCatching { file.table(index).let { table -> table.lines.map { table.word(it[3]) to (it[1] ?: 0) } } }.getOrNull()
        }.orEmpty().filter { it.first.isNotBlank() }
        if (list.size > 1) return list.map { (title, at) -> Parser.unescapeEntities(title, false) to at }
        val start = Regex("""<reference[^>]*>""", RegexOption.IGNORE_CASE).findAll(text.latin1(0, minOf(text.size, 64 * 1024))).map { it.value }
            .firstOrNull { it.contains(Regex("""type\s*=\s*['"]?toc""", RegexOption.IGNORE_CASE)) }
            ?.let { Regex("""filepos\s*=\s*['"]?(\d+)""", RegexOption.IGNORE_CASE).find(it) }?.groupValues?.get(1)?.toIntOrNull() ?: return emptyList()
        if (start >= text.size) return emptyList()
        val end = starts.firstOrNull { it > start } ?: text.size
        return Jsoup.parse(String(text, start, end - start, file.charset)).select("a[filepos]").mapNotNull { link ->
            link.attr("filepos").toIntOrNull()?.takeIf { link.hasText() }?.let { link.text() to it }
        }
    }

    private fun page(start: Int, end: Int): String {
        val anchors = targets.subSet(start, maxOf(end, start)).map { outsideTag(text, it, start) - start to "at$it" }
        val page = Jsoup.parse(String(withAnchors(text.copyOfRange(start, end), anchors), file.charset))
        page.select("guide, reference").remove()
        // Tags with a prefix of their own aren't known in a page.
        page.allElements.filter { ':' in it.tagName() }.forEach(Element::unwrap)
        page.allElements.forEach { element -> element.attributes().map { it.key }.filter { ':' in it || !it.matches(NAME) }.forEach(element::removeAttr) }
        page.select("[filepos]").forEach { link ->
            link.attr("filepos").toIntOrNull()?.let { link.attr("href", addressOf(it)) }
            link.removeAttr("filepos")
        }
        page.select("img").forEach { picture ->
            val name = picture.attr("recindex").toIntOrNull()?.let { files.nameOf(it - 1) }
            if (name != null) picture.attr("src", name) else picture.remove()
            picture.removeAttr("recindex")
        }
        // These books have no margins of their own, and count on a small one here.
        page.head().appendElement("style").appendChild(DataNode("blockquote{margin:0 0 0 1em}"))
        return xhtml(page)
    }

    private companion object {
        const val LONG_PAGE = 256 * 1024
        val NAME = Regex("[A-Za-z_][A-Za-z0-9_.-]*")
    }
}

/**
 * A book in the newer format (KF8, AZW3). Its text holds each page as a skeleton followed by
 * the fragments that go into it, and after the pages its style sheets and drawings.
 */
private class Kf8(private val file: MobiFile, private val text: ByteArray) {
    private val files = MobiFiles(file)

    /** Where each part of the text starts and ends. The pages are the first part, and in some files the only one, without a list. */
    private val parts: List<IntRange> = file.field(192).takeIf { it != NONE }?.let { index ->
        val record = runCatching { file.record(index) }.getOrNull() ?: return@let null
        if (record.latin1(0, 4) == "FDST") List(record.u32(8).toInt()) { record.u32(12 + it * 8).toInt() until record.u32(16 + it * 8).toInt() } else null
    }.orEmpty()

    private class Fragment(val insertAt: Int, val start: Int, val length: Int)

    /** A page: where its skeleton is in the text, and the numbers of its [fragments]. */
    private class Skeleton(val start: Int, val length: Int, val fragments: IntRange)

    private val fragments = file.table(file.field(248)).lines.let { lines -> lines.map { Fragment(it.name.trim().toInt(), it[6]!!, it[6, 1]!!) } }
    private val skeletons = buildList {
        var next = 0
        file.table(file.field(252)).lines.forEach { line ->
            val count = line[1]!!
            add(Skeleton(line[6]!!, line[6, 1]!!, next until next + count))
            next += count
        }
    }

    /** The places that links lead to, as a fragment and how far into it. */
    private val targets = linkedSetOf<Pair<Int, Int>>()

    fun convert(): ConvertedBook {
        val contents = contents()
        POSITION.findAll(text.latin1()).forEach { targetOf(it)?.let(targets::add) }
        val used = skeletons.indices.filter { !skeletons[it].fragments.isEmpty() || skeletons[it].length > 0 }
        val pages = used.map { i -> Page(nameOf(i)) { page(skeletons[i]) } }.ifEmpty { throw ConvertException("This book has no pages") }
        // The pages name their files as they are made, so they are made once before the files are listed.
        for (page in pages) page.content()
        val cover = file.cover?.let(files::nameOf)
        return ConvertedBook(
            file.title, file.authors, file.language, pages, contents, files.all.values.toList(), cover,
            rightToLeft = file.rightToLeft, fixedLayout = file.fixedLayout,
        )
    }

    private fun contents(): List<Heading> = file.field(244).takeIf { it != NONE }?.let { index ->
        // A book without a good list of contents can still be read.
        runCatching {
            val table = file.table(index)
            // The list has all the headings of one depth, then those of the next, so it is put in the order of the book.
            table.lines.mapNotNull { line ->
                val target = (line[6] ?: return@mapNotNull null) to (line[6, 1] ?: 0)
                if (target.first !in fragments.indices) return@mapNotNull null
                targets += target
                target to Heading(Parser.unescapeEntities(table.word(line[3]), false).ifBlank { "Untitled" }, addressOf(target), line[4] ?: 0)
            }.sortedWith(compareBy({ it.first.first }, { it.first.second }, { it.second.depth })).map { it.second }
        }.getOrNull()
    }.orEmpty()

    private fun nameOf(page: Int) = "part$page.xhtml"

    private fun targetOf(link: MatchResult): Pair<Int, Int>? {
        val fragment = link.groupValues[1].toIntOrNull(32) ?: return null
        return (fragment to (link.groupValues[2].toIntOrNull(32) ?: 0)).takeIf { fragment in fragments.indices }
    }

    private fun addressOf(target: Pair<Int, Int>): String = nameOf(skeletons.indexOfFirst { target.first in it.fragments }.coerceAtLeast(0)) + "#" + anchorOf(target)

    private fun anchorOf(target: Pair<Int, Int>) = "at${target.first}-${target.second}"

    private fun page(skeleton: Skeleton): String {
        var page = text.copyOfRange(skeleton.start, skeleton.start + skeleton.length)
        val base = skeleton.start + skeleton.length
        // Where each fragment ends up. One put in before others moves them.
        val placed = mutableMapOf<Int, Int>()
        for (number in skeleton.fragments) {
            val fragment = fragments[number]
            val at = (fragment.insertAt - skeleton.start).coerceIn(0, page.size)
            page = page.copyOf(at) + text.copyOfRange(base + fragment.start, base + fragment.start + fragment.length) + page.copyOfRange(at, page.size)
            placed.keys.toList().forEach { if (placed.getValue(it) >= at) placed[it] = placed.getValue(it) + fragment.length }
            placed[number] = at
        }
        val anchors = targets.filter { it.first in placed }.map { outsideTag(page, (placed.getValue(it.first) + it.second).coerceAtMost(page.size), 0) to anchorOf(it) }
        val linked = withLinks(String(withAnchors(page, anchors), file.charset))
        val document = Jsoup.parse(linked, "", Parser.xmlParser())
        // Some books have pages that aren't XHTML.
        val whole = if (document.selectFirst("html > body") != null) document else Jsoup.parse(linked)
        whole.allElements.forEach { it.removeAttr("aid") }
        file.pageSize?.takeIf { file.fixedLayout && whole.selectFirst("meta[name=viewport]") == null }?.let { (width, height) ->
            whole.selectFirst("head")?.appendElement("meta")?.attr("name", "viewport")?.attr("content", "width=$width, height=$height")
        }
        return xhtml(whole)
    }

    /** [content] with the book's own kinds of links made into file names. */
    private fun withLinks(content: String): String {
        // A drawing that shows pictures has to be in the page itself, as one in a file of its own can't load them.
        val drawn = DRAWING.replace(content) { match -> partOf(match.groupValues[1])?.let(::drawing).orEmpty() }
        val placed = POSITION.replace(drawn) { targetOf(it)?.let(::addressOf) ?: "" }
        return RESOURCE.replace(placed) { match ->
            val number = match.groupValues[2].toIntOrNull(32) ?: return@replace ""
            if (match.groupValues[1] == "embed") files.nameOf(number - 1).orEmpty() else flow(number, match.groupValues[3])
        }
    }

    private fun partOf(number: String): String? = number.toIntOrNull(32)?.let(parts::getOrNull)?.let { String(text, it.first, it.last + 1 - it.first, file.charset) }

    /** The drawing in [part] without what only a file of its own has at the start. */
    private fun drawing(part: String): String = part.substring(part.indexOf("<svg").coerceAtLeast(0))

    /** The file name of the style sheet or drawing that is the part [number] of the text. */
    private fun flow(number: Int, type: String): String {
        val css = type.isEmpty() || type == "text/css"
        val name = "flow$number." + if (css) "css" else "svg"
        if (name !in files.all) {
            val part = parts.getOrNull(number)?.let { String(text, it.first, it.last + 1 - it.first, file.charset) } ?: return ""
            // Named first, as a style sheet can take in itself.
            files.all[name] = BookFile(name, if (css) "text/css" else "image/svg+xml") { ByteArray(0) }
            val linked = withLinks(part).toByteArray()
            files.all[name] = BookFile(name, if (css) "text/css" else "image/svg+xml") { linked }
        }
        return name
    }

    private companion object {
        val POSITION = Regex("""kindle:pos:fid:(\w+):off:(\w+)""")
        val RESOURCE = Regex("""kindle:(flow|embed):(\w+)(?:\?mime=(\w+/[-+.\w]+))?""")
        val DRAWING = Regex("""<img[^<>]*\ssrc="kindle:flow:(\w+)\?mime=image/svg\+xml"[^<>]*>""")
    }
}
