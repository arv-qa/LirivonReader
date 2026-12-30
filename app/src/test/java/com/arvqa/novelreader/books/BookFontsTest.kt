package com.arvqa.novelreader.books

import android.app.Application
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.shared.util.AbsoluteUrl
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** On a simulated Android, for its addresses. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BookFontsTest {
    private val folder = Files.createTempDirectory("fonts").toFile()
    private val ttf = byteArrayOf(0, 1, 0, 0, 5, 6)

    @Test
    fun aFontIsKeptUnderASafeName() {
        assertEquals("Literata Book.ttf", copyFont(ttf.inputStream(), "Literata Book.ttf", folder))
        assertEquals("a b.otf", copyFont("OTTO".byteInputStream(), "a\"b.ttf", folder))
        assertEquals("etc x.ttf", copyFont(ttf.inputStream(), "../etc/x.ttf", folder))
        assertEquals("Font.ttf", copyFont(ttf.inputStream(), "", folder))
        assertEquals(setOf("Literata Book.ttf", "a b.otf", "etc x.ttf", "Font.ttf"), folder.list()!!.toSet())
    }

    @Test
    fun otherFilesAreRefusedAndLeaveNothing() {
        assertNull(copyFont("PK".byteInputStream(), "a.ttf", folder))
        assertNull(copyFont("wOF2 and more".byteInputStream(), "a.woff2", folder))
        assertEquals(0, folder.list()!!.size)
    }

    @Test
    fun aPageGetsOnlyTheFontsThereAre() {
        val app = RuntimeEnvironment.getApplication()
        val fonts = File(app.filesDir, "fonts").apply { mkdirs() }
        File(fonts, "A code.ttf").writeBytes(ttf)
        File(app.filesDir, "secret.ttf").writeBytes(ttf)
        val files = FontFiles(app)
        assertEquals(listOf("A code.ttf"), BookFonts(app).names)
        assertNotNull(files[addressOf("A code.ttf")])
        assertNull(files[addressOf("../secret.ttf")])
        assertNull(files[addressOf("other.ttf")])
        assertNull(files[AbsoluteUrl("https://readium_package/one.xhtml")!!])
    }
}
