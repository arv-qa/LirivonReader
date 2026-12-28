package com.arvqa.novelreader.books.convert

import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/*
 * Reading Amazon's KFX files, written after the KFX reader of ebook-rs,
 * https://github.com/SV-stark/ebook-rs, and changed to keep headings, emphasis and lists.
 * MIT License, Copyright (c) 2026 SV-Stark:
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

/** The start of a KFX file whose text is locked with copy protection. */
private const val LOCKED_START = "\u00EADRMION\u00EE"

/** Whether a file is KFX, locked or not, by its [start], as one character for each byte. */
internal fun isKfx(start: String): Boolean =
    // The version follows, in two bytes of which the second is 0.
    (start.startsWith("CONT") && start.startsWith("\u0000", 5)) || start.startsWith(LOCKED_START)

/** The book in a KFX [file]. Each of its sections is a page. The pictures are read later, from the same [file]. */
internal fun convertKfx(file: RandomAccessFile): ConvertedBook = KfxFile(file).read()

private fun damaged() = ConvertException("This book is damaged and can't be opened")

/** Amazon's numbers for the names of fields, kinds of record and values. */
private object Kfx {
    // Fields.
    const val NAME = 4
    const val IMPORTS = 6
    const val SYMBOLS = 7
    const val MAX_ID = 8
    const val FONT_STYLE = 12
    const val FONT_WEIGHT = 13
    const val ALIGNMENT = 34
    const val BASELINE = 44
    const val LIST_STYLE = 100
    const val PAGE_TEMPLATES = 141
    const val EVENTS = 142
    const val OFFSET = 143
    const val LENGTH = 144
    const val CONTENT = 145
    const val CHILDREN = 146
    const val COLUMN_SPAN = 148
    const val ROW_SPAN = 149
    const val ELEMENT_ID = 155
    const val STYLE = 157
    const val TYPE = 159
    const val LOCATION = 165
    const val READING_ORDERS = 169
    const val SECTIONS = 170
    const val RESOURCE = 175
    const val STORY = 176
    const val LINK = 179
    const val POSITION = 183
    const val WEB_ADDRESS = 186
    const val DIRECTION = 192
    const val NAVIGATION_TYPE = 235
    const val LABEL = 241
    const val LABEL_TEXT = 244
    const val TARGET = 246
    const val ENTRIES = 247
    const val METADATA = 258
    const val VALUE = 307
    const val NAVIGATION = 392
    const val INDEX = 403
    const val COMPRESSION = 410
    const val PROTECTION = 411
    const val RECORDS_OFFSET = 413
    const val RECORDS_LENGTH = 414
    const val SYMBOLS_OFFSET = 415
    const val SYMBOLS_LENGTH = 416
    const val CATEGORIES = 491
    const val KEY = 492
    const val ALT_TEXT = 584
    const val HEADING_LEVEL = 790

    // Kinds of record, where they differ from the fields.
    const val PICTURE = 164
    const val STORYLINE = 259
    const val SECTION = 260
    const val ANCHOR = 266
    const val BOOK_NAVIGATION = 389
    const val NAVIGATION_CONTAINER = 391
    const val PICTURE_DATA = 417
    const val BOOK_METADATA = 490
    const val DOCUMENT = 538

    // Values.
    const val RIGHT = 61
    const val HEADER = 151
    const val CONTENTS = 212
    const val IMAGE = 271
    const val LIST = 276
    const val LIST_ITEM = 277
    const val TABLE = 278
    const val CENTER = 320
    const val NUMERIC = 343
    const val BOLD = 361
    const val SUPERSCRIPT = 370
    const val SUBSCRIPT = 371
    const val RIGHT_TO_LEFT = 375
    const val ITALIC = 382
    const val BODY = 454
    const val FOOTER = 455
    const val RULE = 596
}

private class KfxFile(private val file: RandomAccessFile) {
    /** The records that hold values, by kind and then by symbol. */
    private val records = HashMap<Int, LinkedHashMap<Int, Any?>>()

    /** Where each picture is in the file, by name. */
    private val pictureData = HashMap<String, LongRange>()
    private var textLeft = MAX_TEXT_BYTES

    /** The names this book adds after Amazon's own. */
    private var names = emptyList<Any?>()
    private var firstName = 0

    private val pictureNames = HashMap<Int, String>()
    private val pageOf = HashMap<Long, Int>()
    private val targets = HashSet<Long>()

    /** Stories already shown. Each has one place, and a damaged book could nest one in itself. */
    private val shown = HashSet<Int>()

    fun read(): ConvertedBook {
        readRecords()
        val document = records[Kfx.DOCUMENT]?.values?.firstOrNull()
        val order = sections(document).ifEmpty { sections(records[Kfx.METADATA]?.values?.firstOrNull()) }
        if (order.isEmpty()) throw ConvertException("This book has no pages")

        val pictures = records[Kfx.PICTURE].orEmpty().mapNotNull { (symbol, picture) ->
            val place = pictureData[picture[Kfx.LOCATION] as? String] ?: return@mapNotNull null
            // A page can't show some kinds, such as JPEG XR.
            val (type, ending) = typeOf(bytes(place.first, minOf(16, place.last + 1 - place.first))) ?: return@mapNotNull null
            val name = "picture${pictureNames.size}.$ending"
            pictureNames[symbol] = name
            ConvertedBook.BookFile(name, type) { bytes(place.first, place.last + 1 - place.first) }
        }

        val stories = order.map { section -> storiesIn(records[Kfx.SECTION]?.get(section)[Kfx.PAGE_TEMPLATES]) }
        stories.forEachIndexed { page, ids ->
            findElements(records[Kfx.SECTION]?.get(order[page]), page)
            ids.forEach { findElements(records[Kfx.STORYLINE]?.get(it), page) }
        }
        records[Kfx.ANCHOR].orEmpty().values.forEach { anchor -> (anchor[Kfx.POSITION][Kfx.ELEMENT_ID] as? Long)?.let(targets::add) }
        val contents = contents()
        contents.forEach { targets += it.first }

        val title = metadata("title")
        val pages = stories.mapIndexed { page, ids ->
            val body = buildString { ids.forEach { story(it, this) } }
            val content = """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>${clean(title.orEmpty())}</title></head><body>$body</body></html>"""
            ConvertedBook.Page(pageName(page)) { content }
        }
        return ConvertedBook(
            title, listOfNotNull(metadata("author")), metadata("language"), pages, contents.map { it.second }, pictures,
            cover = metadata("cover_image")?.let { pictureNames[firstName + names.indexOf(it)] },
            rightToLeft = document[Kfx.DIRECTION] == Symbol(Kfx.RIGHT_TO_LEFT),
        )
    }

    private fun readRecords() {
        val top = bytes(0, minOf(18, file.length()))
        if (top.latin1().startsWith(LOCKED_START)) throw LockedException()
        val header = ByteBuffer.wrap(top).order(ByteOrder.LITTLE_ENDIAN)
        val dataStart = header.getInt(6)
        val info = ionValue(header.getInt(10).toLong(), header.getInt(14).toLong())
        if (info.number(Kfx.PROTECTION) != 0L) throw LockedException()
        if (info.number(Kfx.COMPRESSION) != 0L) throw ConvertException("This kind of KFX file can't be opened")

        val table = ionValue(info.number(Kfx.SYMBOLS_OFFSET), info.number(Kfx.SYMBOLS_LENGTH))
        names = table[Kfx.SYMBOLS].items()
        firstName = table[Kfx.IMPORTS].items().firstOrNull().number(Kfx.MAX_ID).toInt() + 1

        val list = ByteBuffer.wrap(text(info.number(Kfx.RECORDS_OFFSET), info.number(Kfx.RECORDS_LENGTH))).order(ByteOrder.LITTLE_ENDIAN)
        while (list.remaining() >= 24) {
            val symbol = list.getInt()
            val kind = list.getInt()
            val from = Math.addExact(dataStart.toLong(), list.getLong())
            val end = Math.addExact(from, list.getLong())
            if (kind != Kfx.PICTURE_DATA && kind !in KINDS) continue
            // Each record has a header of its own, which gives its length.
            val data = from + ByteBuffer.wrap(bytes(from + 6, 4)).order(ByteOrder.LITTLE_ENDIAN).getInt()
            if (kind == Kfx.PICTURE_DATA) {
                (names.getOrNull(symbol - firstName) as? String)?.let { pictureData[it] = data until end }
            } else {
                records.getOrPut(kind) { LinkedHashMap() }[symbol] = ionValue(data, end - data)
            }
        }
    }

    private fun bytes(from: Long, length: Long): ByteArray {
        if (from < 0 || length < 0 || length > file.length() - from) throw damaged()
        file.seek(from)
        return ByteArray(Math.toIntExact(length)).also { file.readFully(it) }
    }

    /** Like [bytes], for what stays in memory. */
    private fun text(from: Long, length: Long): ByteArray {
        if (length > textLeft) throw ConvertException("This book is too large")
        return bytes(from, length).also { textLeft -= it.size }
    }

    private fun ionValue(from: Long, length: Long): Any? = Ion(text(from, length)).read()

    private fun sections(document: Any?): List<Int> =
        document[Kfx.READING_ORDERS].items().firstOrNull()[Kfx.SECTIONS].items().mapNotNull { (it as? Symbol)?.id }

    private fun metadata(key: String): String? = records[Kfx.BOOK_METADATA].orEmpty().values.asSequence()
        .flatMap { it[Kfx.CATEGORIES].items() }.flatMap { it[Kfx.METADATA].items() }
        .firstOrNull { it[Kfx.KEY] == key }[Kfx.VALUE] as? String

    private fun storiesIn(value: Any?): List<Int> = when (value) {
        is Map<*, *> -> value.flatMap { (field, inside) -> if (field == Kfx.STORY && inside is Symbol) listOf(inside.id) else storiesIn(inside) }
        is List<*> -> value.flatMap(::storiesIn)
        else -> emptyList()
    }.distinct()

    /** Notes which page each element is on, for links and the table of contents. */
    private fun findElements(value: Any?, page: Int) {
        when (value) {
            is Map<*, *> -> value.forEach { (field, inside) -> if (field == Kfx.ELEMENT_ID && inside is Long) pageOf[inside] = page else findElements(inside, page) }
            is List<*> -> value.forEach { findElements(it, page) }
        }
    }

    /** The table of contents, each line with the element it leads to. */
    private fun contents(): List<Pair<Long, ConvertedBook.Heading>> = records[Kfx.BOOK_NAVIGATION].orEmpty().values.asSequence()
        .flatMap { it.items() }.flatMap { it[Kfx.NAVIGATION].items() }
        .map { if (it is Symbol) records[Kfx.NAVIGATION_CONTAINER]?.get(it.id) else it }
        .firstOrNull { it[Kfx.NAVIGATION_TYPE] == Symbol(Kfx.CONTENTS) }.headings(0)

    /** A line that leads nowhere is left out, and what is under it moves up. */
    private fun Any?.headings(depth: Int): List<Pair<Long, ConvertedBook.Heading>> = this[Kfx.ENTRIES].items().flatMap { entry ->
        val label = (entry[Kfx.LABEL][Kfx.LABEL_TEXT] as? String)?.trim()
        val target = entry[Kfx.TARGET][Kfx.ELEMENT_ID] as? Long
        val address = target?.let(::hrefOf)
        if (label.isNullOrEmpty() || address == null) return@flatMap entry.headings(depth)
        listOf(target to ConvertedBook.Heading(label, address, depth)) + entry.headings(depth + 1)
    }

    private fun pageName(page: Int) = "page$page.xhtml"

    private fun hrefOf(element: Long): String? = pageOf[element]?.let { "${pageName(it)}#e$element" }

    private fun linkOf(block: Any?): String? {
        val anchor = records[Kfx.ANCHOR]?.get((block[Kfx.LINK] as? Symbol)?.id) ?: return null
        return anchor[Kfx.WEB_ADDRESS] as? String ?: (anchor[Kfx.POSITION][Kfx.ELEMENT_ID] as? Long)?.let(::hrefOf)
    }

    private fun story(id: Int, out: StringBuilder) {
        if (shown.add(id)) records[Kfx.STORYLINE]?.get(id)[Kfx.CHILDREN].items().forEach { block(it, out) }
    }

    private fun block(block: Any?, out: StringBuilder) {
        when ((block[Kfx.TYPE] as? Symbol)?.id) {
            Kfx.IMAGE -> picture(block)?.let { out.tag("p", block) { append(linked(it, linkOf(block))) } }
            Kfx.RULE -> out.append("<hr/>\n")
            Kfx.LIST -> out.tag(if (value(block, Kfx.LIST_STYLE) == Kfx.NUMERIC) "ol" else "ul", block) {
                block[Kfx.CHILDREN].items().forEach { tag("li", it) { inside(it, this) } }
            }
            Kfx.TABLE -> out.tag("table", block) { rows(block).forEach { row(it, this) } }
            else -> {
                val level = (block[Kfx.HEADING_LEVEL] as? Long)?.takeIf { it in 1..6 }
                if (hasText(block)) out.tag(if (level == null) "p" else "h$level", block) { line(block, this, bold = level == null) }
                else out.tag("div", block) { inside(block, this) }
            }
        }
    }

    /** What an item, a cell or a box holds: its own text, or more blocks. */
    private fun inside(block: Any?, out: StringBuilder) {
        if (hasText(block)) return line(block, out)
        block[Kfx.CHILDREN].items().forEach { block(it, out) }
        (block[Kfx.STORY] as? Symbol)?.let { story(it.id, out) }
    }

    /** The rows, which can be grouped in a header, a body and a footer. */
    private fun rows(table: Any?): List<Any?> = table[Kfx.CHILDREN].items().flatMap {
        if ((it[Kfx.TYPE] as? Symbol)?.id in setOf(Kfx.HEADER, Kfx.BODY, Kfx.FOOTER)) it[Kfx.CHILDREN].items() else listOf(it)
    }

    private fun row(row: Any?, out: StringBuilder) = out.tag("tr", row) {
        row[Kfx.CHILDREN].items().forEach { cell ->
            val spans = listOf("colspan" to Kfx.COLUMN_SPAN, "rowspan" to Kfx.ROW_SPAN)
                .mapNotNull { (name, field) -> (cell[field] as? Long)?.takeIf { it > 1 }?.let { " $name=\"$it\"" } }
            tag("td", cell, spans.joinToString("")) { inside(cell, this) }
        }
    }

    private fun picture(block: Any?): String? = pictureNames[(block[Kfx.RESOURCE] as? Symbol)?.id]
        ?.let { """<img src="$it" alt="${clean(block[Kfx.ALT_TEXT] as? String ?: "")}"/>""" }

    /** Text is kept apart from its block, in lists, or sits between the pictures on its line. */
    private fun hasText(block: Any?) = block[Kfx.CONTENT] != null || block[Kfx.CHILDREN].items().any { it is String }

    private fun line(block: Any?, out: StringBuilder, bold: Boolean = true) {
        val pictures = HashMap<Int, String>()
        val content = block[Kfx.CONTENT]
        val text = when (content) {
            is String -> content
            null -> buildString {
                block[Kfx.CHILDREN].items().forEach {
                    if (it is String) append(it) else {
                        pictures[codePointCount(0, length)] = picture(it).orEmpty()
                        append(PICTURE_PLACE)
                    }
                }
            }
            else -> records[Kfx.CONTENT]?.get((content[Kfx.NAME] as? Symbol)?.id)[Kfx.CHILDREN].items().getOrNull(content.number(Kfx.INDEX).toInt()) as? String ?: ""
        }
        // Places in the text count whole characters, so an emoji is one.
        val characters = text.codePoints().toArray()
        val whole = Look(block, if (bold) value(block, Kfx.FONT_WEIGHT) else null)
        val events = block[Kfx.EVENTS].items().mapNotNull { event ->
            val from = event.number(Kfx.OFFSET).coerceIn(0, characters.size.toLong()).toInt()
            val to = event.number(Kfx.LENGTH).coerceIn(0, (characters.size - from).toLong()).toInt() + from
            Triple(from, to, Look(event, value(event, Kfx.FONT_WEIGHT))).takeIf { from < to }
        }
        val edges = (events.flatMap { listOf(it.first, it.second) } + pictures.keys.flatMap { listOf(it, it + 1) } + 0 + characters.size).distinct().sorted()
        for ((from, to) in edges.zipWithNext()) {
            // The later of two overlapping events is the inner one, and wins.
            val look = events.filter { it.first <= from && to <= it.second }.fold(whole) { outer, event -> event.third.over(outer) }
            out.append(look.wrap(pictures[from] ?: clean(String(characters, from, to - from))))
        }
    }

    /** How a run of text looks, with null for what it leaves as it is. */
    private inner class Look(val weight: Int?, val style: Int?, val baseline: Int?, val link: String?) {
        constructor(block: Any?, weight: Int?) : this(weight, value(block, Kfx.FONT_STYLE), value(block, Kfx.BASELINE), linkOf(block))

        fun over(outer: Look) = Look(weight ?: outer.weight, style ?: outer.style, baseline ?: outer.baseline, link ?: outer.link)

        fun wrap(html: String): String {
            var result = html
            if (weight == Kfx.BOLD) result = "<b>$result</b>"
            if (style == Kfx.ITALIC) result = "<i>$result</i>"
            if (baseline == Kfx.SUPERSCRIPT) result = "<sup>$result</sup>"
            if (baseline == Kfx.SUBSCRIPT) result = "<sub>$result</sub>"
            return linked(result, link)
        }
    }

    private fun linked(html: String, href: String?) = if (href == null) html else """<a href="${clean(href)}">$html</a>"""

    /** The value of a [property] that a block sets itself or takes from its style. */
    private fun value(block: Any?, property: Int): Int? {
        val style = records[Kfx.STYLE]?.get((block[Kfx.STYLE] as? Symbol)?.id)
        return ((block[property] ?: style[property]) as? Symbol)?.id
    }

    private fun StringBuilder.tag(name: String, block: Any?, attributes: String = "", inside: StringBuilder.() -> Unit) {
        append('<').append(name).append(attributes)
        (block[Kfx.ELEMENT_ID] as? Long)?.takeIf { it in targets }?.let { append(" id=\"e").append(it).append('"') }
        when (value(block, Kfx.ALIGNMENT)) {
            Kfx.CENTER -> append(" style=\"text-align: center\"")
            Kfx.RIGHT -> append(" style=\"text-align: right\"")
        }
        append('>')
        inside()
        append("</").append(name).append(">\n")
    }

    private companion object {
        const val PICTURE_PLACE = '\uFFFC'

        /** The kinds of record that are read; the rest is about page positions and features. */
        val KINDS = setOf(
            Kfx.CONTENT, Kfx.STYLE, Kfx.PICTURE, Kfx.METADATA, Kfx.STORYLINE, Kfx.SECTION, Kfx.ANCHOR,
            Kfx.BOOK_NAVIGATION, Kfx.NAVIGATION_CONTAINER, Kfx.BOOK_METADATA, Kfx.DOCUMENT,
        )
    }
}

/** Text for a page or an attribute, without the control characters XML doesn't allow. */
private fun clean(text: String): String = escaped(text.filter { it >= ' ' || it == '\n' || it == '\t' })

/** A name in a KFX file, given by its number. */
private data class Symbol(val id: Int)

@Suppress("UNCHECKED_CAST")
private operator fun Any?.get(field: Int): Any? = (this as? Map<Int, Any?>)?.get(field)
private fun Any?.items(): List<Any?> = this as? List<*> ?: emptyList()
private fun Any?.number(field: Int): Long = this[field] as? Long ?: 0

/**
 * Amazon Ion 1.0, the binary JSON that KFX is written in. A value is
 * a Boolean, Long, [Symbol], String, List or Map by symbol number; kinds a book doesn't need,
 * such as fractions and dates, are null. Annotations are left out.
 */
private class Ion(private val data: ByteArray) {
    private var at = 0

    fun read(): Any? {
        if (byte() != 0xE0 || byte() != 1 || byte() != 0 || byte() != 0xEA) throw damaged()
        return value(data.size, 0)
    }

    private fun byte(): Int = data.u8(at++)

    private fun value(limit: Int, depth: Int): Any? {
        if (depth > MAX_DEPTH) throw damaged()
        val header = byte()
        val type = header shr 4
        val size = header and 0xF
        if (size == 15) return null
        if (type == 1) return size == 1
        val length = if (size == 14 || (type == 13 && size == 1)) number() else size.toLong()
        if (length > limit - at) throw damaged()
        val stop = at + length.toInt()
        val result: Any? = when (type) {
            2 -> integer(stop)
            3 -> -integer(stop)
            7 -> Symbol(Math.toIntExact(integer(stop)))
            8 -> String(data, at, length.toInt(), Charsets.UTF_8)
            11, 12 -> buildList { while (at < stop) add(value(stop, depth + 1)) }
            13 -> buildMap { while (at < stop) put(Math.toIntExact(number()), value(stop, depth + 1)) }
            14 -> {
                val annotations = number()
                if (annotations > stop - at) throw damaged()
                at += annotations.toInt()
                value(stop, depth + 1)
            }
            else -> null
        }
        at = stop
        return result
    }

    private fun integer(stop: Int): Long {
        var result = 0L
        while (at < stop) result = (result shl 8) or byte().toLong()
        return result
    }

    /** A number in groups of seven bits, the last of which has the top bit set. */
    private fun number(): Long {
        var result = 0L
        while (true) {
            val next = byte()
            if (result > Int.MAX_VALUE) throw damaged()
            result = (result shl 7) or (next and 0x7F).toLong()
            if (next and 0x80 != 0) return result
        }
    }

    private companion object {
        const val MAX_DEPTH = 64
    }
}
