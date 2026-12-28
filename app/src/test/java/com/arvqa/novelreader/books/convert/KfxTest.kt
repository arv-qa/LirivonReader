package com.arvqa.novelreader.books.convert

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class KfxTest {
    @Test
    fun readsWhatTheBookSaysAboutItself() {
        val book = convert(kfx())
        assertEquals("A & B", book.title)
        assertEquals(listOf("Ann"), book.authors)
        assertEquals("en", book.language)
        assertEquals("picture0.png", book.cover)
        assertArrayEquals(PNG, book.files.single().content())
        assertFalse(book.rightToLeft)
        assertTrue(convert(kfx(direction = 375)).rightToLeft)
    }

    @Test
    fun keepsHeadingsAndTheContentsThatLeadToThem() {
        val book = convert(kfx(text(1, "One", 790 to 2)))
        assertTrue(page(book), page(book).contains("""<h2 id="e1">One</h2>"""))
        assertEquals(listOf("Start page0.xhtml#e1 0", "Later page1.xhtml#e900 1"), book.contents.map { "${it.title} ${it.address} ${it.depth}" })
    }

    @Test
    fun keepsEmphasisAndLinksInsideEachOther() {
        // A link over "b c d", with "c" in italic, after an emoji that counts as one character.
        val events = listOf(mapOf(143 to 2, 144 to 5, 179 to Sym(LINK)), mapOf(143 to 4, 144 to 1, 157 to Sym(ITALIC)))
        val page = page(convert(kfx(text(1, "😀 b c d", 142 to events))))
        assertTrue(page, page.contains("""😀 <a href="page1.xhtml#e900">b </a><a href="page1.xhtml#e900"><i>c</i></a><a href="page1.xhtml#e900"> d</a></p>"""))
    }

    @Test
    fun keepsListsTablesAndPicturesInTheirLine() {
        val list = mapOf(159 to Sym(276), 100 to Sym(343), 146 to listOf(text(null, "first") + (159 to Sym(277))))
        val row = mapOf(159 to Sym(279), 146 to listOf(text(null, "cell", 148 to 2)))
        val table = mapOf(159 to Sym(278), 146 to listOf(mapOf(159 to Sym(454), 146 to listOf(row))))
        val picture = mapOf(159 to Sym(271), 175 to Sym(PICTURE), 584 to "a \"star\"")
        val page = page(convert(kfx(list, table, mapOf(159 to Sym(269), 146 to listOf("see ", picture, " here"))))).replace("\n", "")
        assertTrue(page, page.contains("<ol><li>first</li></ol>"))
        assertTrue(page, page.contains("""<table><tr><td colspan="2">cell</td></tr></table>"""))
        assertTrue(page, page.contains("""<p>see <img src="picture0.png" alt="a &quot;star&quot;"/> here</p>"""))
    }

    @Test
    fun makesPagesThatAreWellFormed() {
        val page = page(convert(kfx(text(1, "a\u00A0<b> & \u0001\"c\""))))
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(page.byteInputStream())
        assertEquals("a\u00A0<b> & \"c\"", document.getElementsByTagName("p").item(0).textContent)
    }

    @Test
    fun showsAStoryThatHoldsItselfOnlyOnce() {
        val page = page(convert(kfx(text(1, "once"), mapOf(159 to Sym(270), 176 to Sym(STORY)))))
        assertEquals(1, page.split("once").size - 1)
    }

    @Test
    fun knowsLockedBooksAndLeavesThemLocked() {
        val locked = byteArrayOf(0xEA.toByte()) + "DRMION".toByteArray() + 0xEE.toByte() + ByteArray(50)
        assertTrue(isKfx(locked.latin1()))
        assertThrows(LockedException::class.java) { convert(locked) }
        assertThrows(LockedException::class.java) { convert(kfx(protection = 1)) }
        assertTrue(isKfx(kfx().latin1()))
        assertFalse(isKfx("CONTENTS of this book"))
    }

    @Test
    fun refusesDamagedFilesWithoutHanging() {
        val whole = kfx(text(1, "One"))
        for (size in 4 until whole.size step 7) convertOrRefuse(whole.copyOf(size))
        for (at in 4 until whole.size) for (value in listOf(0x00, 0x8E, 0xFF)) convertOrRefuse(whole.copyOf().also { it[at] = value.toByte() })
    }

    /** openBook tells the reader about both of these kinds of failure. */
    private fun convertOrRefuse(file: ByteArray) {
        try {
            convert(file)
        } catch (_: ConvertException) {
        } catch (_: LockedException) {
        } catch (_: java.io.IOException) {
        } catch (_: RuntimeException) {
        }
    }

    private fun page(book: ConvertedBook) = book.pages.first().content()

    private fun convert(bytes: ByteArray): ConvertedBook {
        val file = File.createTempFile("book", ".kfx")
        try {
            file.writeBytes(bytes)
            return RandomAccessFile(file, "r").use { from ->
                val book = convertKfx(from)
                // Read while the file is open, as writeEpub does.
                val files = book.files.map { part -> part.content().let { ConvertedBook.BookFile(part.name, part.type) { it } } }
                ConvertedBook(book.title, book.authors, book.language, book.pages, book.contents, files, book.cover, book.rightToLeft)
            }
        } finally {
            file.delete()
        }
    }

    // What follows writes a small KFX file: two sections, the first holding the given blocks.

    private class Sym(val id: Int)

    private fun text(id: Int?, text: String, vararg more: Pair<Int, Any>): Map<Int, Any> =
        mapOf<Int, Any>(159 to Sym(269), 145 to text) + (if (id == null) emptyMap() else mapOf(155 to id)) + more

    private fun kfx(vararg blocks: Map<Int, Any>, direction: Int = 376, protection: Int = 0): ByteArray {
        fun entry(label: String, target: Int, children: List<Any> = emptyList()) =
            mapOf(241 to mapOf(244 to label), 246 to mapOf(155 to target), 247 to children)
        val about = mapOf("title" to "A & B", "author" to "Ann", "language" to "en", "cover_image" to NAMES[PICTURE - 852])
        val records = listOf(
            Triple(490, 348, ion(mapOf(491 to listOf(mapOf(258 to about.map { mapOf(492 to it.key, 307 to it.value) }))))),
            Triple(538, 348, ion(mapOf(192 to Sym(direction), 169 to listOf(mapOf(170 to listOf(Sym(SECTION), Sym(SECTION + 1))))))),
            Triple(389, 348, ion(listOf(mapOf(392 to listOf(mapOf(235 to Sym(212), 247 to listOf(entry("Start", 1, listOf(entry("Later", 900)))))))))),
            Triple(260, SECTION, ion(mapOf(141 to listOf(mapOf(176 to Sym(STORY)))))),
            Triple(260, SECTION + 1, ion(mapOf(141 to listOf(mapOf(176 to Sym(STORY + 1)))))),
            Triple(259, STORY, ion(mapOf(146 to blocks.toList()))),
            Triple(259, STORY + 1, ion(mapOf(146 to listOf(text(900, "Second"))))),
            Triple(157, ITALIC, ion(mapOf(12 to Sym(382)))),
            Triple(266, LINK, ion(mapOf(183 to mapOf(155 to 900)))),
            Triple(164, PICTURE, ion(mapOf(165 to NAMES[DATA - 852]))),
            Triple(417, DATA, PNG),
        )
        val index = ByteBuffer.allocate(records.size * 24).order(ByteOrder.LITTLE_ENDIAN)
        val content = ByteArrayOutputStream()
        for ((kind, symbol, data) in records) {
            val record = "ENTY".toByteArray() + byteArrayOf(1, 0, 10, 0, 0, 0) + data
            index.putInt(symbol).putInt(kind).putLong(content.size().toLong()).putLong(record.size.toLong())
            content.write(record)
        }
        val names = ion(mapOf(6 to listOf(mapOf(4 to "YJ_symbols", 8 to 851)), 7 to NAMES))
        val namesAt = 18 + index.capacity()
        val info = ion(mapOf(411 to protection, 413 to 18, 414 to index.capacity(), 415 to namesAt, 416 to names.size))
        val infoAt = namesAt + names.size
        val top = ByteBuffer.allocate(18).order(ByteOrder.LITTLE_ENDIAN).put("CONT".toByteArray()).putShort(2)
            .putInt(infoAt + info.size).putInt(infoAt).putInt(info.size)
        return top.array() + index.array() + names + info + content.toByteArray()
    }

    private fun ion(value: Any): ByteArray = byteArrayOf(0xE0.toByte(), 1, 0, 0xEA.toByte()) + encoded(value)

    private fun encoded(value: Any): ByteArray = when (value) {
        is Int -> tagged(2, integer(value))
        is Sym -> tagged(7, integer(value.id))
        is String -> tagged(8, value.toByteArray())
        is List<*> -> tagged(11, value.fold(ByteArray(0)) { all, item -> all + encoded(item!!) })
        is Map<*, *> -> tagged(13, value.entries.fold(ByteArray(0)) { all, (field, item) -> all + number(field as Int) + encoded(item!!) })
        else -> error("Unknown kind of value")
    }

    /** A length of 14 says that a number with the real one follows. For a struct, so does 1. */
    private fun tagged(type: Int, content: ByteArray): ByteArray =
        if (content.size < 14 && content.size != 1) byteArrayOf((type shl 4 or content.size).toByte()) + content
        else if (content.size == 1 && type != 13) byteArrayOf((type shl 4 or 1).toByte()) + content
        else byteArrayOf((type shl 4 or 14).toByte()) + number(content.size) + content

    private fun integer(value: Int): ByteArray = ByteBuffer.allocate(4).putInt(value).array().dropWhile { it == 0.toByte() }.toByteArray()

    private fun number(value: Int): ByteArray =
        generateSequence(value) { (it shr 7).takeIf { rest -> rest > 0 } }.map { (it and 0x7F).toByte() }.toList().reversed().toByteArray()
            .also { it[it.size - 1] = (it.last().toInt() or 0x80).toByte() }

    private companion object {
        /** The book's own names, which are numbered from 852. */
        val NAMES = listOf("section0", "section1", "story0", "story1", "italic", "link", "picture", "resource/data")
        const val SECTION = 852
        const val STORY = 854
        const val ITALIC = 856
        const val LINK = 857
        const val PICTURE = 858
        const val DATA = 859
        val PNG = byteArrayOf(0x89.toByte()) + "PNG\r\n\u001A\n and the rest".toByteArray()
    }
}
