package com.arvqa.novelreader.books

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookMarkupTest {
    private fun clean(body: String, xml: Boolean = true) =
        withoutScripts("""<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>T</title></head><body>$body</body></html>""".toByteArray(), xml)
            .decodeToString()

    @Test
    fun keepsAnOrdinaryPageAsItIs() {
        val body = """<h1 id="c1">One</h1><p class="x">It’s <em>fine</em>.<br /><img src="a.jpg" alt="javascript: a guide" /></p><a id="n"></a>"""
        assertTrue(clean(body).contains(body))
    }

    @Test
    fun removesScriptsWhateverTheirPrefixOrCase() {
        for (script in listOf("<script>bad()</script>", "<SCRIPT src=\"bad.js\"/>", "<svg:script>bad()</svg:script>")) {
            assertEquals(clean("<p>a</p>"), clean("<p>a</p>$script"))
        }
    }

    @Test
    fun removesHandlersAndScriptLinks() {
        for (attribute in listOf("onclick=\"bad()\"", "href=\"javascript:bad()\"", "xlink:href=\" java&#10;script:bad()\"", "to=\"JavaScript:bad()\"")) {
            assertFalse(attribute, clean("<a $attribute>x</a>").contains("bad"))
        }
    }

    @Test
    fun removesFramesAndRefreshesAndKeepsWhatAnObjectFallsBackTo() {
        val page = clean("""<iframe src="data:text/html,bad"/><meta http-equiv="refresh" content="0;url=bad"/><object data="bad"><img src="ok.png"/></object>""")
        assertFalse(page.contains("bad"))
        assertTrue(page.contains("""<img src="ok.png" />"""))
    }

    @Test
    fun removesStyleSheetsThatCanWriteScripts() {
        val page = withoutScripts("""<?xml-stylesheet type="text/xsl" href="bad.xsl"?><html><body/></html>""".toByteArray(), xml = true)
        assertFalse(page.decodeToString().contains("bad"))
    }

    @Test
    fun removesHandlersAddedByTheDoctype() {
        val page = withoutScripts("""<!DOCTYPE html [<!ATTLIST body onload CDATA "bad()">]><html><body>&nbsp;ok</body></html>""".toByteArray(), xml = true)
        assertTrue(page.decodeToString().endsWith("</head><body>&#xa0;ok</body></html>"))
    }

    @Test
    fun refusesInlineScriptsOnEveryPage() {
        val rule = "Content-Security-Policy"
        for (page in listOf("<html><head><title>T</title></head><body/></html>", "<html><head/><body/></html>", "<html><body/></html>")) {
            for (xml in listOf(true, false)) {
                assertTrue(page, withoutScripts(page.toByteArray(), xml).decodeToString().contains(Regex("<head>\\s*<meta http-equiv=\"$rule\"")))
            }
        }
        // A drawing has no head to hold it.
        assertFalse(withoutScripts("<svg xmlns=\"http://www.w3.org/2000/svg\"/>".toByteArray(), xml = true).decodeToString().contains(rule))
    }

    @Test
    fun leavesNoTagsInText() {
        val page = "<html><head><style>p::before { content: '<b>' } @media (400px <= width) {}</style></head><body><!-- <b> --><p title=\"<b>\">a &lt;b> c</p></body></html>"
        val clean = withoutScripts(page.toByteArray(), xml = false).decodeToString()
        assertFalse(clean, clean.contains("<b>"))
        assertTrue(clean, clean.contains("a &lt;b&gt; c") && clean.contains("400px <= width"))
        assertTrue(clean("<p><![CDATA[a <b> c]]></p>").contains("<p>a &lt;b&gt; c</p>"))
    }

    @Test
    fun readsOtherCharsetsAndLooseHtml() {
        val page = "<?xml version=\"1.0\" encoding=\"windows-1251\"?><html><body><p>Глава</p></body></html>".toByteArray(charset("windows-1251"))
        assertTrue(withoutScripts(page, xml = true).decodeToString().contains("Глава"))
        assertTrue(clean("<p>one<p>two<script>bad()</script>", xml = false).let { it.contains("two") && !it.contains("bad") })
    }

    @Test
    fun knowsMarkupByItsStart() {
        assertTrue(startsLikeMarkup("\uFEFF \n<html/>".toByteArray()))
        assertTrue(startsLikeMarkup("\u000C<html/>".toByteArray()))
        assertTrue(startsLikeMarkup("<html/>".toByteArray(Charsets.UTF_16)))
        assertFalse(startsLikeMarkup(byteArrayOf(0x89.toByte(), 'P'.code.toByte())))
        assertFalse(startsLikeMarkup(ByteArray(0)))
    }
}
