package com.arvqa.novelreader.books.convert

import java.io.ByteArrayOutputStream
import java.io.RandomAccessFile
import java.nio.charset.Charset
import java.util.zip.InflaterInputStream
import org.jsoup.parser.Parser

/*
 * Reading Kindle and MOBI files (MOBI, PRC, AZW, AZW3), written after mobi.js of foliate-js,
 * https://github.com/johnfactotum/foliate-js, Copyright (c) 2022 John Factotum, MIT License:
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of this software
 * and associated documentation files (the "Software"), to deal in the Software without
 * restriction, including without limitation the rights to use, copy, modify, merge, publish,
 * distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the
 * Software is furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all copies or
 * substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING
 * BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
 * NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM,
 * DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */

/** A number that means "none" in these files. */
internal const val NONE = 0xFFFFFFFFL

internal fun ByteArray.u8(at: Int): Int = this[at].toInt() and 0xFF
internal fun ByteArray.u16(at: Int): Int = (u8(at) shl 8) or u8(at + 1)
internal fun ByteArray.u32(at: Int): Long = (u16(at).toLong() shl 16) or u16(at + 2).toLong()

/** The number at [at], or [NONE] when the header is too short to have it. */
private fun ByteArray.optional(at: Int, end: Int): Long = if (at + 4 <= minOf(end, size)) u32(at) else NONE

internal fun ByteArray.latin1(from: Int = 0, to: Int = size): String = String(this, from, to - from, Charsets.ISO_8859_1)

/** A Kindle or MOBI file, which is a list of records: the book's header, its text in pieces, and its pictures and tables. */
internal class MobiFile(private val file: RandomAccessFile) {
    private val offsets: LongArray

    /** The record the book starts at. Some files hold the book twice, first for older Kindles. */
    private var start = 0
    private var header: ByteArray
    private val resources: Int

    init {
        val top = ByteArray(78).also { file.readFully(it) }
        if (top.latin1(60, 68) != "BOOKMOBI") throw ConvertException("This kind of file can't be opened")
        val list = ByteArray(top.u16(76) * 8).also { file.readFully(it) }
        offsets = LongArray(list.size / 8 + 1) { if (it < list.size / 8) list.u32(it * 8) else file.length() }
        header = file(0)
        if (!hasBook(header)) throw if (encrypted) LockedException() else ConvertException("This is a very old kind of MOBI file, which can't be opened")
        val firstPicture = header.u32(108)
        val newer = extra(121).firstOrNull()?.takeIf { it.size >= 4 }?.u32(0) ?: NONE
        if (version < 8 && newer in 1 until offsets.size - 1) {
            val second = file(newer.toInt())
            if (hasBook(second)) {
                start = newer.toInt()
                header = second
            }
        }
        resources = if (firstPicture == NONE) offsets.size else firstPicture.toInt()
    }

    private fun hasBook(header: ByteArray) = header.size >= 132 && header.latin1(16, 20) == "MOBI"

    private val headerEnd get() = 16 + header.u32(20).toInt()
    val version: Int get() = header.u32(36).toInt()

    /** Whether the file says that its text is locked with copy protection. */
    val encrypted: Boolean get() = header.size > 13 && header.u16(12) != 0
    val charset: Charset = charsetOf(header.u32(28))

    /** The number in the header at [at], of a table's record or [NONE]. */
    fun field(at: Int): Long = header.optional(at, headerEnd)

    private fun file(record: Int): ByteArray {
        val size = offsets[record + 1] - offsets[record]
        if (size !in 0..MAX_TEXT_BYTES) throw ConvertException("This book is damaged and can't be opened")
        file.seek(offsets[record])
        return ByteArray(size.toInt()).also { file.readFully(it) }
    }

    /** The record [number], counted from the start of the book. */
    fun record(number: Long): ByteArray = file(start + Math.toIntExact(number))

    /** The values that the header's extra part has for [type]. */
    private fun extra(type: Int): List<ByteArray> {
        if (header.u32(128) and 0x40 == 0L || header.latin1(headerEnd, headerEnd + 4) != "EXTH") return emptyList()
        val found = mutableListOf<ByteArray>()
        var at = headerEnd + 12
        repeat(header.u32(headerEnd + 8).toInt()) {
            val length = header.u32(at + 4).toInt()
            if (length < 8) return found
            if (header.u32(at) == type.toLong()) found += header.copyOfRange(at + 8, at + length)
            at += length
        }
        return found
    }

    private fun texts(type: Int): List<String> = extra(type).map { Parser.unescapeEntities(String(it, charset), false).trim() }.filter { it.isNotEmpty() }

    val title: String?
        get() = texts(503).firstOrNull() ?: try {
            Parser.unescapeEntities(String(header, header.u32(84).toInt(), header.u32(88).toInt(), charset), false).trim().ifEmpty { null }
        } catch (e: IndexOutOfBoundsException) {
            null // A damaged title doesn't keep the book from being read.
        }
    val authors: List<String> get() = texts(100)
    val language: String? get() = texts(524).firstOrNull()
    val rightToLeft: Boolean get() = texts(527).firstOrNull() == "rtl"
    val fixedLayout: Boolean get() = texts(122).firstOrNull() == "true"

    /** The width and height that the pages of a fixed-layout book are made for. */
    val pageSize: Pair<String, String>?
        get() = Regex("""(\d+)x(\d+)""").find(texts(126).firstOrNull().orEmpty())?.let { it.groupValues[1] to it.groupValues[2] }

    /** The number of the cover among the pictures, from 0, or null. */
    val cover: Int?
        get() = listOf(201, 202).firstNotNullOfOrNull { type -> extra(type).firstOrNull()?.takeIf { it.size >= 4 }?.u32(0)?.takeIf { it != NONE }?.toInt() }

    /** The picture or font [number], from 0, or null when the file lacks it. */
    fun resource(number: Int): ByteArray? {
        val record = resources + number
        if (number < 0 || record >= offsets.size - 1) return null
        val content = file(record)
        return if (content.size > 24 && content.latin1(0, 4) == "FONT") font(content) else content
    }

    /** Undoes how a font is packed: its start is mixed with a key that lies beside it, and it is compressed. */
    private fun font(record: ByteArray): ByteArray {
        val flags = record.u32(8).toInt()
        val font = record.copyOfRange(record.u32(12).toInt(), record.size)
        val keyLength = record.u32(16).toInt()
        val key = record.u32(20).toInt()
        if (flags and 2 != 0 && keyLength > 0) {
            for (i in 0 until minOf(if (keyLength == 16) 1024 else 1040, font.size)) font[i] = (font.u8(i) xor record.u8(key + i % keyLength)).toByte()
        }
        return if (flags and 1 != 0) inflated(font) else font
    }

    private fun inflated(packed: ByteArray): ByteArray {
        val all = ByteArrayOutputStream()
        val from = InflaterInputStream(packed.inputStream())
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = from.read(buffer)
            if (read < 0) return all.toByteArray()
            all.write(buffer, 0, read)
            if (all.size() > MAX_TEXT_BYTES) throw ConvertException("This book is too large")
        }
    }

    /** All of the book's text, unpacked. */
    fun text(): ByteArray {
        val unpack: (ByteArray) -> ByteArray = when (header.u16(0)) {
            1 -> { it -> it }
            2 -> ::unpackPalmDoc
            17480 -> Huffman(record(header.u32(112)), (1 until header.u32(116)).map { record(header.u32(112) + it) })::unpack
            else -> throw ConvertException("This book is damaged and can't be opened")
        }
        val flags = field(240).takeIf { it != NONE }?.toInt() ?: 0
        val all = ByteArrayOutputStream()
        for (i in 1L..header.u16(8)) {
            val piece = record(i)
            all.write(unpack(piece.copyOf(endOfText(piece, flags))))
            if (all.size() > MAX_TEXT_BYTES) throw ConvertException("This book is too large")
        }
        return all.toByteArray()
    }

    /** Where the text in [piece] ends, as [flags] tell what else is after it. */
    private fun endOfText(piece: ByteArray, flags: Int): Int {
        var end = piece.size
        repeat(Integer.bitCount(flags ushr 1)) {
            var length = 0
            for (i in maxOf(end - 4, 0) until end) {
                val byte = piece.u8(i)
                // The bit marks where the number starts.
                if (byte and 0x80 != 0) length = 0
                length = (length shl 7) or (byte and 0x7F)
            }
            end = (end - length).coerceAtLeast(0)
        }
        if (flags and 1 != 0 && end > 0) end = (end - (piece.u8(end - 1) and 3) - 1).coerceAtLeast(0)
        return end
    }
}

/** The text is locked with copy protection, which the app doesn't remove. */
internal class LockedException : Exception()

internal fun charsetOf(number: Long): Charset = if (number == 65001L) Charsets.UTF_8 else charset("windows-1252")

internal fun unpackPalmDoc(packed: ByteArray): ByteArray {
    var out = ByteArray(8192)
    var size = 0
    fun put(byte: Int) {
        if (size == out.size) out = out.copyOf(size * 2)
        out[size++] = byte.toByte()
    }
    var i = 0
    while (i < packed.size) {
        val byte = packed.u8(i++)
        when {
            // The next 1 to 8 bytes as they are.
            byte in 1..8 -> repeat(minOf(byte, packed.size - i)) { put(packed.u8(i++)) }
            byte < 0x80 -> put(byte)
            byte >= 0xC0 -> {
                put(' '.code)
                put(byte xor 0x80)
            }
            // A piece of what came before: how far back, and how long.
            i < packed.size -> {
                val pair = (byte shl 8) or packed.u8(i++)
                val back = (pair and 0x3FFF) ushr 3
                repeat((pair and 7) + 3) { put(out[size - back].toInt()) }
            }
        }
    }
    return out.copyOf(size)
}

/** Unpacks text by the codes in the record [codes] for the phrases in [phrases]. */
internal class Huffman(codes: ByteArray, phrases: List<ByteArray>) {
    /** For the first 8 bits of a code: whether they tell its length, that length, and its highest value. */
    private val short: LongArray
    private val lowest = LongArray(33)
    private val highest = LongArray(33)
    private val dictionary = mutableListOf<ByteArray>()
    private val unpacked = mutableListOf<Boolean>()

    init {
        require(codes.latin1(0, 4) == "HUFF")
        val first = codes.u32(8).toInt()
        val second = codes.u32(12).toInt()
        short = LongArray(256) { codes.u32(first + it * 4) }
        for (length in 1..32) {
            lowest[length] = codes.u32(second + (length - 1) * 8)
            highest[length] = codes.u32(second + (length - 1) * 8 + 4)
        }
        phrases.forEach { record ->
            require(record.latin1(0, 4) == "CDIC")
            val start = record.u32(4).toInt()
            val count = minOf(1L shl record.u32(12).toInt(), record.u32(8) - dictionary.size).toInt()
            repeat(count) {
                val at = start + record.u16(start + it * 2)
                val length = record.u16(at)
                dictionary += record.copyOfRange(at + 2, at + 2 + (length and 0x7FFF))
                unpacked += length and 0x8000 != 0
            }
        }
    }

    fun unpack(packed: ByteArray): ByteArray = unpack(packed, 0)

    private fun unpack(packed: ByteArray, depth: Int): ByteArray {
        // Phrases are made of others. A damaged file can have one made of itself.
        if (depth > 32) throw ConvertException("This book is damaged and can't be opened")
        val out = ByteArrayOutputStream()
        val end = packed.size * 8
        var at = 0
        while (at < end) {
            val bits = bitsAt(packed, at)
            val entry = short[(bits ushr 24).toInt()]
            var length = (entry and 0x1F).toInt()
            var high = entry ushr 8
            if (entry and 0x80 == 0L) {
                while (bits ushr (32 - length) < lowest[length]) length++
                high = highest[length]
            }
            require(length > 0)
            at += length
            if (at > end) break
            val phrase = (high - (bits ushr (32 - length))).toInt()
            if (!unpacked[phrase]) {
                dictionary[phrase] = unpack(dictionary[phrase], depth + 1)
                unpacked[phrase] = true
            }
            out.write(dictionary[phrase])
            if (out.size() > MAX_TEXT_BYTES) throw ConvertException("This book is too large")
        }
        return out.toByteArray()
    }

    /** The 32 bits from bit [at], with zeros after the end. */
    private fun bitsAt(packed: ByteArray, at: Int): Long {
        var bits = 0L
        for (i in at / 8..at / 8 + 4) bits = (bits shl 8) or (if (i < packed.size) packed.u8(i) else 0).toLong()
        return (bits ushr (8 - at % 8)) and 0xFFFFFFFFL
    }
}

/** A line of a table in the file: its name, and the values it has for each tag. */
internal class TableLine(val name: String, private val tags: Map<Int, List<Int>>) {
    operator fun get(tag: Int, place: Int = 0): Int? = tags[tag]?.getOrNull(place)
}

/** A table in the file, and the words that its values point to. */
internal class MobiTable(val lines: List<TableLine>, private val words: Map<Int, String>) {
    fun word(at: Int?): String = words[at].orEmpty()
}

/** Reads the table whose header is the record [index]. */
internal fun MobiFile.table(index: Long): MobiTable {
    val header = record(index)
    require(header.latin1(0, 4) == "INDX")
    val records = header.u32(24)
    val charset = charsetOf(header.u32(28))
    val tagsAt = header.u32(4).toInt()
    require(header.latin1(tagsAt, tagsAt + 4) == "TAGX")
    // How each line's values are packed: a tag, how many values it has at a time, a mask, and whether a byte of flags ends.
    val kinds = (12 until header.u32(tagsAt + 4).toInt() step 4).map { at -> IntArray(4) { header.u8(tagsAt + at + it) } }
    val flagBytes = header.u32(tagsAt + 8).toInt()

    val words = mutableMapOf<Int, String>()
    for (i in 0 until header.u32(52)) {
        val record = record(index + records + 1 + i)
        val reader = Numbers(record, 0)
        while (reader.at < record.size) {
            val at = reader.at
            val length = reader.next()
            words[(i * 0x10000).toInt() + at] = String(record, minOf(reader.at, record.size), length.coerceIn(0, maxOf(record.size - reader.at, 0)), charset)
            reader.at += length
        }
    }

    val lines = mutableListOf<TableLine>()
    for (i in 1..records) {
        val record = record(index + i)
        require(record.latin1(0, 4) == "INDX")
        val places = record.u32(20).toInt() + 4
        for (j in 0 until record.u32(24).toInt()) {
            val at = record.u16(places + 2 * j)
            val nameEnd = at + 1 + record.u8(at)
            lines += TableLine(record.latin1(at + 1, nameEnd), values(record, nameEnd, flagBytes, kinds))
        }
    }
    return MobiTable(lines, words)
}

private fun values(record: ByteArray, start: Int, flagBytes: Int, kinds: List<IntArray>): Map<Int, List<Int>> {
    val reader = Numbers(record, start + flagBytes)
    var flags = start
    // First come all the lengths, then all the values.
    class Kind(val tag: Int, val count: Int?, val bytes: Int)
    val present = mutableListOf<Kind>()
    kinds.forEach { (tag, each, mask, end) ->
        if (end and 1 != 0) {
            flags++
            return@forEach
        }
        val value = record.u8(flags) and mask
        present += when {
            value == mask && Integer.bitCount(mask) > 1 -> Kind(tag, null, reader.next())
            value == mask -> Kind(tag, each, 0)
            else -> Kind(tag, (value ushr Integer.numberOfTrailingZeros(mask)) * each, 0)
        }
    }
    return present.associate { kind ->
        val values = mutableListOf<Int>()
        if (kind.count != null) {
            repeat(kind.count) { values += reader.next() }
        } else {
            val end = reader.at + kind.bytes
            require(end <= record.size)
            while (reader.at < end) values += reader.next()
        }
        kind.tag to values
    }
}

/** Reads numbers of 1 to 4 bytes, whose last byte has its top bit set. Past the end of the record, which can have odd bytes there, they are 0. */
private class Numbers(private val from: ByteArray, var at: Int) {
    fun next(): Int {
        var value = 0
        for (i in 0 until 4) {
            val byte = if (at < from.size) from.u8(at) else 0x80
            at++
            value = (value shl 7) or (byte and 0x7F)
            if (byte and 0x80 != 0) break
        }
        return value
    }
}
