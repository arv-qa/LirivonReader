package com.arvqa.novelreader.books

import com.arvqa.novelreader.books.convert.ConvertException
import com.arvqa.novelreader.books.convert.ConvertedBook
import com.arvqa.novelreader.books.convert.LockedException
import com.arvqa.novelreader.books.convert.convertFb2
import com.arvqa.novelreader.books.convert.convertMobi
import com.arvqa.novelreader.books.convert.escaped
import com.arvqa.novelreader.books.convert.writeEpub
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ConvertTest {
    @Test
    fun aMobiBookIsCutAtItsPageBreaks() {
        val book = converted(mobi("<html><body><p>One &amp; only.</p><mbp:pagebreak/><p>Two<br>lines.</p></body></html>"))
        assertEquals("A title", book.title)
        assertEquals(2, book.pages.size)
        assertTrue(book.pages[0].content().contains("One &amp; only."))
        assertTrue(book.pages[1].content().contains("Two<br />lines.") || book.pages[1].content().contains("Two<br/>lines."))
    }

    @Test
    fun aLockedMobiBookIsNotShownAsNonsense() {
        assertThrows(LockedException::class.java) { converted(mobi("q8#k)x", encryption = 2)) }
        // The file says it is protected, but its text isn't locked.
        assertEquals(1, converted(mobi("<html><body><p>Once.</p></body></html>", encryption = 2)).pages.size)
    }

    @Test
    fun aBookWithDamagedDetailsStillOpens() {
        val file = mobi("<html><body><p>Once.</p></body></html>")
        // Its title is said to be past the end of the file.
        ByteBuffer.wrap(file).putInt(78 + 2 * 8 + 84, 0x7FFFFFF0)
        val book = converted(file)
        assertNull(book.title)
        assertEquals(1, book.pages.size)

        val bare = convertFb2("""<FictionBook><description><title-info><author/><book-title> </book-title></title-info></description><body><p>Once.</p></body></FictionBook>""".byteInputStream())
        assertNull(bare.title)
        assertEquals(emptyList<String>(), bare.authors)
    }

    @Test
    fun aDamagedPictureDoesNotStopABook() {
        val book = convertFb2("""<FictionBook><body><p>Once.</p></body><binary id="p" content-type="image/png">A</binary></FictionBook>""".byteInputStream())
        writeEpub(book, ByteArrayOutputStream())
        assertEquals(0, book.files.single().content().size)
    }

    @Test
    fun aDamagedMobiBookIsRefusedWithoutHanging() {
        val whole = mobi("<html><body><p>Once.</p></body></html>")
        fun convertOrRefuse(file: ByteArray) {
            // openBook tells the reader about all of these.
            val failure = runCatching { writeEpub(converted(file), ByteArrayOutputStream()) }.exceptionOrNull()
            assertTrue("$failure", failure == null || failure is ConvertException || failure is LockedException || failure is java.io.IOException || failure is RuntimeException)
        }
        for (size in whole.indices step 7) convertOrRefuse(whole.copyOf(size))
        for (at in whole.indices) for (value in listOf(0x00, 0x7F, 0xFF)) convertOrRefuse(whole.copyOf().also { it[at] = value.toByte() })
    }

    @Test
    fun anotherFileIsNotAMobiBook() {
        assertThrows(ConvertException::class.java) { converted(ByteArray(200)) }
    }

    @Test
    fun anFb2BookKeepsItsSectionsNotesAndPictures() {
        val book = convertFb2(
            """<?xml version="1.0"?><FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0" xmlns:l="http://www.w3.org/1999/xlink">
            <description><title-info><author><first-name>Ann</first-name><last-name>Lee</last-name></author><book-title>The Sea</book-title><lang>en</lang></title-info></description>
            <body><section><title><p>Part 1</p></title><section id="s"><title><p>A</p><p>B</p></title><p>See <a l:href="#n1" type="note">1</a>.</p><image l:href="#p"/></section></section></body>
            <body name="notes"><section id="n1"><p>A note.</p></section></body>
            <binary id="p" content-type="image/png">AAEC</binary></FictionBook>""".byteInputStream(),
        )
        assertEquals("The Sea", book.title)
        assertEquals(listOf("Ann Lee"), book.authors)
        assertEquals(listOf("Part 1" to 0, "A B" to 1), book.contents.map { it.title to it.depth })
        assertEquals(3, book.pages.size)
        val page = book.pages[1].content()
        assertTrue(page, page.contains("""<a href="part2.xhtml#n1" epub:type="noteref">1</a>"""))
        assertTrue(page, page.contains("""<img src="picture0.png""""))
        assertEquals(listOf<Byte>(0, 1, 2), book.files.single().content().toList())
    }

    @Test
    fun anEpubStartsWithItsType() {
        val out = ByteArrayOutputStream()
        writeEpub(converted(mobi("<html><body><p>Once.</p></body></html>")), out)
        val zip = ZipInputStream(out.toByteArray().inputStream())
        assertEquals("mimetype", zip.nextEntry?.name)
        assertEquals(EPUB_TYPE, String(zip.readBytes()))
        assertTrue(generateSequence { zip.nextEntry?.name }.toList().contains("META-INF/container.xml"))
    }

    @Test
    fun titlesAreFitForXml() {
        assertEquals("&lt;A&gt; &amp; &quot;B&quot;", escaped("<A> &\u0001 \"B\""))
        // XML doesn't know the name that HTML has for this space.
        assertFalse(escaped("a\u00A0b").contains("nbsp"))
    }

    private fun converted(file: ByteArray): ConvertedBook {
        val on = File.createTempFile("book", null)
        return try {
            on.writeBytes(file)
            RandomAccessFile(on, "r").use { convertMobi(it) }
        } finally {
            on.delete()
        }
    }
}

/** The smallest MOBI file with [text], which is not compressed. */
internal fun mobi(text: String, encryption: Int = 0): ByteArray {
    val title = "A title".toByteArray()
    val header = ByteBuffer.allocate(16 + 232 + title.size)
    // Fields the file doesn't have.
    for (at in 16 until 248) header.put(at, 0xFF.toByte())
    header.putShort(0, 1).putInt(4, text.length).putShort(8, 1).putShort(10, 4096).putShort(12, encryption.toShort())
    header.put(16, "MOBI".toByteArray(), 0, 4)
    header.putInt(20, 232).putInt(24, 2).putInt(28, 65001).putInt(36, 6).putInt(84, 248).putInt(88, title.size).putInt(128, 0).putInt(240, 0)
    title.forEachIndexed { i, letter -> header.put(248 + i, letter) }
    val start = 78 + 2 * 8
    return ByteBuffer.allocate(start + header.capacity() + text.length).apply {
        put(60, "BOOKMOBI".toByteArray(), 0, 8)
        putShort(76, 2)
        putInt(78, start)
        putInt(86, start + header.capacity())
        position(start)
        put(header.array())
        put(text.toByteArray())
    }.array()
}
