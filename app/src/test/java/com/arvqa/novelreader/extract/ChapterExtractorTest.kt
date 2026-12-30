package com.arvqa.novelreader.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterExtractorTest {

    private val paragraphs = (1..6).joinToString("<br><br>") { "Paragraph $it. " + "The lanterns thinned as Eli walked on. ".repeat(3) }

    private val bloggerPage = """
        <html><head><title>The Lantern Archive: Chapter 12</title></head><body>
        <div class="header-widget"><h1>The Lantern Archive</h1></div>
        <div class="sidebar"><a href="/p/next-steps.html">Next steps for readers</a></div>
        <div class="post">
          <h3 class="post-title">Chapter 12: The Quiet Gate</h3>
          <div class="post-body entry-content">
            <a href="/2026/11/chapter-11.html">« Previous Chapter</a> | <a href="/p/toc.html">Index</a> |
            <a href="/2026/11/chapter-13.html">Next Chapter »</a>
            <div>$paragraphs</div>
            <ins class="adsbygoogle">ad</ins><script>evil()</script>
            <div class="post-share-buttons">Share</div>
          </div>
        </div>
        <div id="blog-pager"><span id="blog-pager-newer-link"><a href="/2026/11/newer.html">Newer Post</a></span></div>
        </body></html>
    """.trimIndent()

    @Test
    fun bloggerPageGivesTitlesParagraphsAndChapterLinks() {
        val result = ChapterExtractor.extract(bloggerPage, "https://lantern.blogspot.com/2026/11/chapter-12.html")
        val chapter = (result as ExtractionResult.Success).chapter
        assertEquals("The Lantern Archive", chapter.novelTitle)
        assertEquals("Chapter 12: The Quiet Gate", chapter.chapterTitle)
        assertEquals("https://lantern.blogspot.com/2026/11/chapter-11.html", chapter.prevUrl)
        assertEquals("https://lantern.blogspot.com/2026/11/chapter-13.html", chapter.nextUrl)
        val texts = chapter.blocks.filterIsInstance<ReaderBlock.Paragraph>().map { it.text }
        assertEquals(7, texts.size)
        assertEquals("| Index |", texts[0])
        assertTrue(texts[1].startsWith("Paragraph 1."))
        assertTrue(texts.none { "ad" == it || "Share" in it || "evil" in it || "Chapter" in it })
    }

    @Test
    fun bloggerPagerIsTheFallbackForNextChapter() {
        val page = bloggerPage.replace("""<a href="/2026/11/chapter-13.html">Next Chapter »</a>""", "")
        val chapter = (ChapterExtractor.extract(page, "https://lantern.blogspot.com/c12.html") as ExtractionResult.Success).chapter
        assertEquals("https://lantern.blogspot.com/2026/11/newer.html", chapter.nextUrl)
    }

    @Test
    fun chapterLinksThatAreNotWebAddressesAreLeftOut() {
        val page = bloggerPage.replace("/2026/11/chapter-13.html", "javascript:void(0)").replace("/2026/11/chapter-11.html", "file:///a")
        val chapter = (ChapterExtractor.extract(page, "https://lantern.blogspot.com/c12.html") as ExtractionResult.Success).chapter
        assertEquals(null, chapter.nextUrl)
        assertEquals(null, chapter.prevUrl)
    }

    @Test
    fun customDomainBloggerIsDetectedByGenerator() {
        val page = bloggerPage.replace("<head>", """<head><meta name="generator" content="blogger">""")
            .replace("""class="post-body entry-content"""", """class="post-body entry-content" id="body"""")
        val chapter = (ChapterExtractor.extract(page, "https://www.lantern-novels.com/c12.html") as ExtractionResult.Success).chapter
        assertEquals("The Lantern Archive", chapter.novelTitle)
    }

    @Test
    fun otherSitesUseTheDensestElementAndCjkLinks() {
        val body = (1..6).joinToString("") { "<p>第${it}段。" + "灯笼渐渐稀少，只剩下一盏。".repeat(10) + "</p>" }
        val page = """<html><head><title>第十二章</title></head><body><nav>Home</nav><h1>第十二章</h1>
            <article>$body</article><a href="/c11">上一章</a><a href="/c13">下一章</a></body></html>"""
        val chapter = (ChapterExtractor.extract(page, "https://novels.example/c12") as ExtractionResult.Success).chapter
        assertEquals("第十二章", chapter.chapterTitle)
        assertEquals(6, chapter.blocks.size)
        assertEquals("https://novels.example/c11", chapter.prevUrl)
        assertEquals("https://novels.example/c13", chapter.nextUrl)
    }

    @Test
    fun shortTextIsLowConfidenceAndEmptyPageFails() {
        val short = ChapterExtractor.extract("<html><body><p>Just one line.</p></body></html>", "https://a.example/")
        assertTrue(short is ExtractionResult.LowConfidence)
        val empty = ChapterExtractor.extract("<html><body><script>x()</script></body></html>", "https://a.example/")
        assertTrue(empty is ExtractionResult.Failed)
    }

    private fun infiniteReaderPage(vararg numbers: Int) = """<html><head><title>Saintess Chapter ${numbers[0]} - WTR-LAB</title></head><body>
        <div class="reader-container">""" + numbers.joinToString("") { n ->
        """<div class="chapter-wrap"><button><span>Prev</span></button><span>Ch. $n / 833</span><button><span>Next</span></button></div>
        <div id="chapter-$n" class="chapter-container"><span><b>#$n</b>Chapter $n</span>
        <div class="chapter-body">""" + (1..8).joinToString("") { line ->
            """<div data-line="$line" class="wtr-line">Chapter $n line $line. """ + "The demons watched the star map. ".repeat(line * 2) + "</div>"
        } + "</div></div>"
    } + "</div></body></html>"

    @Test
    fun infiniteReaderGivesTheAddressedChapterAndNumberedLinks() {
        val url = "https://wtr-lab.com/en/novel/39094/saintess/chapter-556?service=web"
        val chapter = (ChapterExtractor.extract(infiniteReaderPage(556, 557, 558), url) as ExtractionResult.Success).chapter
        val texts = chapter.blocks.filterIsInstance<ReaderBlock.Paragraph>().map { it.text }
        assertEquals((1..8).map { "Chapter 556 line $it." }, texts.map { it.substringBefore(" The") })
        assertEquals("https://wtr-lab.com/en/novel/39094/saintess/chapter-555?service=web", chapter.prevUrl)
        assertEquals("https://wtr-lab.com/en/novel/39094/saintess/chapter-557?service=web", chapter.nextUrl)
    }

    @Test
    fun infiniteReaderLastChapterHasNoNext() {
        val chapter = (ChapterExtractor.extract(infiniteReaderPage(833), "https://wtr-lab.com/en/novel/1/s/chapter-833") as ExtractionResult.Success).chapter
        assertEquals("https://wtr-lab.com/en/novel/1/s/chapter-832", chapter.prevUrl)
        assertEquals(null, chapter.nextUrl)
    }

    private val line = "The demons watched the star map in silence. "

    private fun genericPage(chapter: String) = """<html><head><title>Chapter 9</title></head><body>
        <ul class="menu">${(1..20).joinToString("") { "<li><a href=\"/n$it\">Novel number $it of the month</a></li>" }}</ul>
        <div class="sidebar"><p>${line.repeat(3)}</p></div>
        $chapter
        <div class="footer"><a href="/c8">Previous</a><a href="/c10">Next</a></div></body></html>"""

    private fun paragraphsOf(page: String) =
        (ChapterExtractor.extract(page, "https://novels.example/c9") as ExtractionResult.Success).chapter
            .blocks.filterIsInstance<ReaderBlock.Paragraph>().map { it.text }

    @Test
    fun paragraphsMarkedByDivsAreReadInFull() {
        val texts = paragraphsOf(genericPage("<main><div class=\"text\">" + (1..10).joinToString("") { "<div>Line $it. ${line.repeat(it)}</div>" } + "</div></main>"))
        assertEquals((1..10).map { "Line $it." }, texts.map { it.substringBefore(" The") })
    }

    @Test
    fun paragraphsWrappedOneByOneAreReadInFull() {
        val texts = paragraphsOf(genericPage("<article>" + (1..10).joinToString("") { "<div class=\"p\"><p>Line $it. ${line.repeat(it)}</p></div>" } + "</article>"))
        assertEquals(10, texts.size)
    }

    @Test
    fun paragraphsSplitByLineBreaksAreReadInFull() {
        val texts = paragraphsOf(genericPage("<div id=\"content\">" + (1..10).joinToString("<br><br>") { "Line $it. ${line.repeat(it)}" } + "</div>"))
        assertEquals(10, texts.size)
    }

    @Test
    fun paragraphsWrappedTwiceAreReadInFull() {
        val texts = paragraphsOf(genericPage("<div class=\"cha-words\">" + (1..10).joinToString("") {
            "<div class=\"para\"><div class=\"dib\"><p>Line $it. ${line.repeat(it)}</p><i class=\"icon\"></i></div></div>"
        } + "</div>"))
        assertEquals((1..10).map { "Line $it." }, texts.map { it.substringBefore(" The") })
    }

    @Test
    fun textHeldTwiceIsShownOnce() {
        val text = (1..6).joinToString("") { "<p>Line $it. ${line.repeat(2)}</p>" }
        val texts = paragraphsOf(genericPage("<article>$text<p>***</p><p>***</p><div class=\"mobile\">$text</div></article>"))
        assertEquals((1..6).map { "Line $it." } + listOf("***", "***"), texts.map { it.substringBefore(" The") })
    }

    @Test
    fun chapterTitleAtTheTopOfTheTextIsDropped() {
        val chapter = (ChapterExtractor.extract(
            genericPage("<article><h1>Chapter 9</h1>" + (1..6).joinToString("") { "<p>Line $it. ${line.repeat(2)}</p>" } + "</article>"),
            "https://novels.example/c9",
        ) as ExtractionResult.Success).chapter
        assertEquals("Chapter 9", chapter.chapterTitle)
        assertTrue(chapter.blocks.none { it is ReaderBlock.Heading })
        assertEquals(6, chapter.blocks.size)
    }

    @Test
    fun outlineNamesTheRuleAndElementsButNoPageText() {
        val outline = ChapterExtractor.outline(bloggerPage, "https://lantern.blogspot.com/2026/11/chapter-12.html")
        assertTrue(outline, outline.startsWith("Rule: Blogger\nResult: Success\nParagraphs: 7,"))
        assertTrue(outline, outline.contains("Previous link: found, next link: found"))
        assertTrue(outline, outline.contains("div.post > div.post-body.entry-content"))
        assertTrue(outline, "lanterns" !in outline && "Quiet Gate" !in outline)
    }

    @Test
    fun aPickedSelectorComesFirstAndOthersStillWorkWithoutIt() {
        val page = "<html><body><div class=\"notes\">" + "Translator notes go here and run long. ".repeat(40) +
            "</div><div class=\"story\">" + (1..6).joinToString("") { "<p>Story paragraph $it. " + "Snow fell on the pass. ".repeat(5) + "</p>" } +
            "</div></body></html>"
        val picked = (ChapterExtractor.extract(page, "https://n.example/c/2", "div.story") as ExtractionResult.Success).chapter
        assertTrue(picked.blocks.first().text.startsWith("Story paragraph 1."))
        // A selector that finds nothing, or that Jsoup can't read, leaves the usual rules.
        assertEquals(
            ChapterExtractor.extract(page, "https://n.example/c/2"),
            ChapterExtractor.extract(page, "https://n.example/c/2", "div.gone"),
        )
        assertEquals(
            ChapterExtractor.extract(page, "https://n.example/c/2"),
            ChapterExtractor.extract(page, "https://n.example/c/2", "div[[["),
        )
        assertTrue(ChapterExtractor.outline(page, "https://n.example/c/2", "div.story").startsWith("Rule: Site pick (div.story)"))
    }

    @Test
    fun aChapterNumberTooLongToCountIsReadLikeAnyPage() {
        val url = "https://n.example/novel/chapter-99999999999999999999"
        assertTrue(ChapterExtractor.extract("<html><body><p>Hello there.</p></body></html>", url) !is ExtractionResult.Success)
    }

    @Test
    fun aPageThatIsTooLongIsNotRead() {
        val page = "<html><body><p>" + "a".repeat(MAX_PAGE_CHARS) + "</p></body></html>"
        assertTrue(ChapterExtractor.extract(page, "https://n.example/c/2") is ExtractionResult.Failed)
        assertTrue(ChapterExtractor.outline(page, "https://n.example/c/2").startsWith("Result: page too long"))
    }

    @Test
    fun aLinkWithALongAndAShortLabelIsFound() {
        val text = (1..6).joinToString("") { "<p>Paragraph $it. ${"The lanterns thinned as Eli walked on. ".repeat(3)}</p>" }
        val page = "<html><body><h1>Chapter 1</h1><div>$text</div><a href='/c/0'><span>Previous</span><span>Prev</span></a>" +
            "<a href='/c/2'><span>Next</span><span>Next</span></a></body></html>"
        val chapter = (ChapterExtractor.extract(page, "https://n.example/c/1") as ExtractionResult.Success).chapter
        assertEquals("https://n.example/c/0", chapter.prevUrl)
        assertEquals("https://n.example/c/2", chapter.nextUrl)
    }

    @Test
    fun aVeryLongLinkIsNoNextLink() {
        val text = (1..6).joinToString("") { "<p>Paragraph $it. ${"The lanterns thinned as Eli walked on. ".repeat(3)}</p>" }
        val page = "<html><body><h1>Chapter 1</h1><div>$text</div><a href='/c/9'>${"next".repeat(20_000)}</a><a href='/c/2'>Next</a></body></html>"
        val chapter = (ChapterExtractor.extract(page, "https://n.example/c/1") as ExtractionResult.Success).chapter
        assertEquals("https://n.example/c/2", chapter.nextUrl)
    }

    /** WebNovel's phone site, which adds the next chapters to the page as the reader scrolls. */
    @Test
    fun webNovelGivesTheAddressedChapterOfSeveral() {
        fun chapter(n: Int) = "<div><h1>Name $n</h1><div id='content-$n'>" + (1..6).joinToString("") { "<p>Chapter $n, line $it. ${"The lanterns thinned. ".repeat(5 * n)}</p>" } + "</div></div>"
        val html = "<html><head><title>Lantern Chapter 2 - Name 2 - WebNovel</title></head><body><div>" + (1..3).joinToString("", transform = ::chapter) +
            "<a href='/book/22/4'><small>Next chapter</small></a></div></body></html>"
        fun read(n: Int) = (ChapterExtractor.extract(html, "https://m.webnovel.com/book/22/$n") as ExtractionResult.Success).chapter
        val second = read(2)
        assertEquals("Lantern", second.novelTitle)
        assertEquals("Name 2", second.chapterTitle)
        assertEquals(6, second.blocks.size)
        assertTrue(second.blocks.all { it.text.startsWith("Chapter 2,") })
        assertEquals("https://m.webnovel.com/book/22/1", second.prevUrl)
        assertEquals("https://m.webnovel.com/book/22/3", second.nextUrl)
        assertEquals("https://m.webnovel.com/book/22/4", read(3).nextUrl)
    }

    /** The blocks of a page whose chapter starts with [html], without the long paragraphs that follow it. */
    private fun blocksOf(html: String): List<ReaderBlock> {
        val page = "<html><body><h1>Chapter 1</h1><div>$html${(1..6).joinToString("") { "<p>Paragraph $it. ${"The lanterns thinned as Eli walked on. ".repeat(3)}</p>" }}</div></body></html>"
        val chapter = (ChapterExtractor.extract(page, "https://a.example/story/1") as ExtractionResult.Success).chapter
        return chapter.blocks.takeWhile { !it.text.startsWith("Paragraph 1.") }
    }

    @Test
    fun italicsAndBoldAreKept() {
        assertEquals(
            listOf(
                ReaderBlock.Paragraph("He was very tired, and slept", listOf(Styled(7, 11, italic = true, bold = false), Styled(23, 28, italic = false, bold = true))),
                ReaderBlock.Paragraph("All of it", listOf(Styled(0, 4, italic = true, bold = false), Styled(4, 6, italic = true, bold = true), Styled(6, 9, italic = true, bold = false))),
            ),
            blocksOf("<p> He was  <em>very</em> tired, and <strong>slept </strong></p><p><i>All <b>of</b> it</i></p>"),
        )
    }

    @Test
    fun stylesWrittenInThePageCountOverTheTags() {
        assertEquals(
            listOf(ReaderBlock.Paragraph("Not bold, but this is", listOf(Styled(14, 18, italic = false, bold = true), Styled(18, 21, italic = true, bold = false)))),
            blocksOf("""<p><b style="font-weight:normal">Not bold, but <span style="font-weight: 700">this</span><span style="font-style:italic"> is</span></b></p>"""),
        )
    }

    @Test
    fun picturesAreKeptWhereTheyAreButNotIcons() {
        assertEquals(
            listOf(
                ReaderBlock.Paragraph("Before"), ReaderBlock.Picture("https://a.example/map.jpg", "The map"), ReaderBlock.Paragraph("after \uD83D\uDE00"),
                ReaderBlock.Picture("https://cdn.example/late.png", ""),
            ),
            blocksOf(
                """<p>Before<img src="/map.jpg" alt=" The  map ">after <img class="emoji" src="/s.png" alt="&#x1F600;"></p>
                <img src="data:image/gif;base64,R0" data-src="https://cdn.example/late.png"><img src="/heart.svg"><img src="/icon.png" width="16"><img>""",
            ),
        )
    }

    @Test
    fun linesBetweenScenesAreKeptOnce() {
        assertEquals(
            listOf(ReaderBlock.Paragraph("One"), ReaderBlock.Break, ReaderBlock.Paragraph("Two"), ReaderBlock.Break),
            blocksOf("<hr><p>One</p><hr><hr><p>Two</p><hr>"),
        )
    }

    @Test
    fun aTableOfWordsStaysATable() {
        assertEquals(
            listOf(ReaderBlock.Table(listOf(listOf("Name", "Eli"), listOf("Level", "12")))),
            blocksOf("<table><tr><th>Name</th><td><p>Eli</p></td></tr><tr><td> </td><td></td></tr><tr><th>Level</th><td>12</td></tr></table>"),
        )
        // One that only frames the text is read as paragraphs.
        assertEquals(listOf(ReaderBlock.Paragraph("[Status]"), ReaderBlock.Paragraph("Level 12")), blocksOf("<table><tr><td>[Status]<br>Level 12</td></tr></table>"))
    }

    @Test
    fun aSecondCopyOfTheTextBringsNoSecondPicture() {
        val long = ReaderBlock.Paragraph("The lanterns thinned as Eli walked on towards the gate.")
        val picture = ReaderBlock.Picture("https://a.example/map.jpg", "")
        assertEquals(listOf(picture, long, picture), ChapterExtractor.withoutRepeats(listOf(picture, long, picture, long, picture, ReaderBlock.Break), null))
        assertEquals(listOf(picture, long), ChapterExtractor.withoutRepeats(listOf(picture, ReaderBlock.Heading("Chapter 1"), long, ReaderBlock.Break), "Chapter 1"))
    }
}
