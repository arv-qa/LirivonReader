package com.arvqa.novelreader.books

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookLinksTest {
    @Test
    fun findsTheLinkInPastedText() {
        assertEquals("https://a.com/b.epub", linkIn("My book https://a.com/b.epub "))
        assertEquals("https://a.com/b.epub", linkIn(" a.com/b.epub"))
        assertNull(linkIn("my book"))
        assertNull(linkIn("file:///sdcard/b.epub"))
        assertNull(linkIn(""))
    }

    @Test
    fun shareLinksBecomeDownloads() {
        val google = "https://drive.usercontent.google.com/download?id=1a-B_c&export=download"
        assertEquals(google, downloadAddress("https://drive.google.com/file/d/1a-B_c/view?usp=sharing"))
        assertEquals(google, downloadAddress("https://drive.google.com/file/u/0/d/1a-B_c/edit#x"))
        assertEquals(google, downloadAddress("https://drive.google.com/open?usp=x&id=1a-B_c"))
        assertEquals("$google&resourcekey=0-Xy", downloadAddress("https://drive.google.com/file/d/1a-B_c/view?resourcekey=0-Xy&usp=sharing"))
        assertEquals("https://www.dropbox.com/scl/fi/a/b.epub?rlkey=k&dl=1", downloadAddress("https://www.dropbox.com/scl/fi/a/b.epub?rlkey=k&dl=0"))
        assertEquals("https://1drv.ms/u/s!abc?e=x&download=1", downloadAddress("https://1drv.ms/u/s!abc?e=x"))
        assertEquals("https://x-my.sharepoint.com/:u:/g/abc?download=1", downloadAddress("https://x-my.sharepoint.com/:u:/g/abc"))
    }

    @Test
    fun otherLinksStayAsTheyAre() {
        listOf("https://a.com/b.epub?x=1", "https://drive.google.com/drive/folders/abc", "https://notdropbox.com/a?dl=0").forEach {
            assertEquals(it, downloadAddress(it))
        }
    }

    @Test
    fun aWebPageIsNotABook() {
        val page = "\n<!DOCTYPE html>".toByteArray()
        val book = "PK\u0003\u0004".toByteArray()
        assertEquals(Answer.WebPage, answer(200, "text/html; charset=utf-8", page))
        assertEquals(Answer.WebPage, answer(200, EPUB_TYPE, page))
        assertEquals(Answer.WebPage, answer(403, null, ByteArray(0)))
        assertEquals(Answer.Error, answer(404, "text/html", page))
        assertEquals(Answer.File, answer(200, "text/html", book))
        assertEquals(Answer.File, answer(200, null, book))
        assertEquals(Answer.File, answer(200, "text/html", "%PDF-1.7".toByteArray()))
        assertEquals(Answer.File, answer(200, "text/html", ("x".repeat(60) + "BOOKMOBI").toByteArray()))
        assertEquals(Answer.File, answer(200, "text/xml", "<?xml version=\"1.0\"?><FictionBook>".toByteArray()))
        // Refused with its reason when it is opened, not taken for a page.
        assertEquals(Answer.File, answer(200, "application/vnd.adobe.adept+xml", "<fulfillmentToken fulfillmentType=\"buy\">".toByteArray()))
    }

    @Test
    fun knowsBookDownloads() {
        assertTrue(isBookDownload("https://a.com/get?id=1", null, EPUB_TYPE))
        assertTrue(isBookDownload("https://a.com/get?id=1", null, "application/pdf; charset=binary"))
        assertTrue(isBookDownload("https://a.com/get?id=1", "attachment; filename=\"A.EPUB\"", "application/octet-stream"))
        assertTrue(isBookDownload("https://a.com/get?id=1", "attachment; filename=a.azw3; size=1", "application/octet-stream"))
        assertTrue(isBookDownload("https://a.com/b.mobi?x=1", null, null))
        assertFalse(isBookDownload("https://a.com/b.zip", "attachment; filename=b.pdf.zip", "application/zip"))
        assertFalse(isBookDownload("https://a.com/b.txt", null, "text/plain"))
    }

    @Test
    fun aFileNameGivesTheTitle() {
        assertEquals("The Sea", titleFrom("The Sea.pdf"))
        assertEquals("The Sea", titleFrom("The Sea.fb2.zip"))
        assertEquals("Vol. 2", titleFrom("Vol. 2"))
    }

    @Test
    fun clearsTheLongestUnusedFirst() {
        val copies = listOf(1L to 1L, 2L to 3L, 3L to 2L).map { (name, used) -> Cached(File("$name"), size = 40, lastUsed = used) }
        assertEquals(listOf("1"), toClear(copies, limit = 100).map { it.file.name })
        assertTrue(toClear(copies, limit = 120).isEmpty())
    }

    @Test
    fun cutsLongTextForSpeaking() {
        assertEquals(listOf("one two", "three"), pieces("one two three", 8))
        assertEquals(listOf("abcd", "ef"), pieces("abcdef", 4))
        assertEquals(listOf("short"), pieces("short", 100))
    }

    @Test
    fun readsAloudFromThePageShown() {
        val texts = listOf("Title", "He nodded.", "She left.", "He nodded.", "The end of it.")
        assertEquals(1, startOf(texts, "He\n nodded.", 0.1))
        assertEquals(3, startOf(texts, "He nodded.", 0.7))
        assertEquals(4, startOf(texts, "end of", 0.0))
        assertEquals(2, startOf(texts, null, 0.5))
        assertEquals(4, startOf(texts, "Not there", 1.0))
    }
}
