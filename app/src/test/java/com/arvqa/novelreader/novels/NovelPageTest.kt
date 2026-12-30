package com.arvqa.novelreader.novels

import com.arvqa.novelreader.offline.FakeSite.Companion.SITE
import org.json.JSONObject
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class NovelPageTest {
    private fun page(body: String, head: String = "") = novelPage("<html><head>$head</head><body>$body</body></html>", "$SITE/novel/lantern")

    private fun status(body: String) = page(body).status

    private fun link(chapter: String, vararg links: String) =
        novelLink(Jsoup.parse(links.joinToString("") { "<a href='$it'>x</a>" }, "$SITE$chapter"), "$SITE$chapter")?.removePrefix(SITE)

    /** The addresses as they are on Royal Road, Webnovel, Novtales, NovelFull and Scribble Hub. */
    @Test
    fun aChapterLinksToItsNovel() {
        assertEquals("/fiction/212/lantern", link("/fiction/212/lantern/chapter/30/1-low-tide", "/", "/fiction", "/fiction/212/lantern", "/fiction/9/salt"))
        assertEquals("/book/2219", link("/book/2219/5958", "/book/2219/5958", "/book/lantern_2219", "/book/2219"))
        assertEquals("/novel/lantern", link("/chapter/lantern-94", "/summaries/lantern", "/novel/lantern?x=1", "/chapter/lantern-93"))
        assertEquals("/lantern.html", link("/lantern/chapter-9.html", "/salt.html", "/lantern.html", "/lantern/chapter-8.html"))
        assertEquals("/series/12/lantern", link("/read/12-lantern/chapter/7/", "/series/12/lantern/"))
    }

    @Test
    fun aChapterWithoutSuchALinkHasNone() {
        assertNull(link("/lantern/chapter-9", "/", "/salt", "/lantern/chapter-8", "https://other.example/lantern"))
        assertNull(link("/lantern/chapter-9/2", "/lantern/chapter-9"))
        assertNull(link("/2026/12/lantern-chapter-9", "/2026/12", "/2026"))
        assertNull(link("/novel/chapter-9", "/novel"))
    }

    @Test
    fun theStatusIsTheOneBesideItsLabel() {
        assertEquals(SiteStatus.Completed, status("<div><h3>Status:</h3><a href='/completed'>Completed</a></div>"))
        assertEquals(SiteStatus.Hiatus, status("<div><span>Status</span><span>Hiatus</span></div>"))
        assertEquals(SiteStatus.Ongoing, status("<p>Status: Ongoing</p>"))
        assertEquals(SiteStatus.Ongoing, status("<li><b>Status</b> Ongoing</li>"))
        assertEquals(SiteStatus.Ongoing, status("<ul><li>Status: <span>Ongoing</span></li></ul>"))
        assertEquals(SiteStatus.Ongoing, status("<table><tr><td>Novel Status</td><td>Ongoing</td></tr></table>"))
        // The reader's own list on the site comes first here, as it does on NovelDex.
        assertEquals(SiteStatus.Ongoing, status("<span>Dropped</span><div><span>Status</span><span>Series ongoing</span></div>"))
    }

    @Test
    fun aBadgeGivesTheStatusWhenItIsTheOnlyOne() {
        assertEquals(SiteStatus.Completed, status("<h1>Lantern</h1><span class='label'>COMPLETED</span><a href='/s'>Ongoing</a><footer><a>Status</a></footer>"))
        assertNull(status("<span>Reading</span><span>Completed</span><span>Dropped</span>"))
        assertNull(status("<h1>Lantern</h1><p>He completed his training.</p><div>Status</div><div>All Ongoing Completed</div>"))
        assertNull(status("<h1>Lantern</h1>"))
    }

    @Test
    fun theCoversAreThePicturesThePageNames() {
        val books = JSONObject("""{"@graph":[{"@type":"WebSite","image":"/logo.png"},{"@type":"Book","image":{"@type":"ImageObject","url":"//img.example/lantern.webp"}}]}""")
        val head = "<meta property='og:image' content='/banner'><script type='application/ld+json'>$books</script><script type='application/ld+json'>{broken</script>" +
            "<meta name='image' content='/covers/lantern.jpg'>"
        assertEquals(listOf("$SITE/banner", "https://img.example/lantern.webp", "$SITE/covers/lantern.jpg"), page("", head).covers)
        assertEquals(emptyList<String>(), page("<img src='/a.png'>").covers)
    }

    private val start = "Eli lights the lanterns of a road that nobody walks."

    private fun book(description: String) = "<script type='application/ld+json'>${JSONObject().put("@type", "Book").put("description", description)}</script>"

    /** As on NovelFull, Wuxiaworld, Royal Road, Webnovel and Novtales. */
    @Test
    fun theSummaryIsWhatThePageSaysOfTheNovel() {
        val other = "<div class='synopsis'>Salt is about someone else, in another novel altogether.</div>"
        assertEquals("$start\n\nThen one does.", page("<div class='desc-text'><p>$start</p> <p>Then <b>one</b> does.</p></div>$other").summary)
        assertEquals("$start\n\nThen one does.", page("<h4>Synopsis</h4><div><span>$start<br><br>Then one does.</span></div><h4>Details</h4><div>The team that translated it, and more.</div>").summary)
        assertEquals("$start\n\nThen one does.", page(other, book("<p>$start</p>\n<p>Then one does.</p>")).summary)
        assertEquals("$start Then one does.", page("<div class='j_synopsis'><p>$start Then one does.</p></div>$other", book(start)).summary)
        assertEquals(start, page("<p class='nv-desc-fade'>$start</p><button class='nv-desc-more'>Read more of this novel, all of it, right here</button>").summary)
    }

    @Test
    fun aPageThatOnlyAdvertisesHasNoSummary() {
        assertNull(page("<div class='summary'>4.5</div>", "<meta name='description' content='Read The Lantern Road online free from your mobile, tablet or PC.'>").summary)
        assertEquals(start, page("", "<meta property='og:description' content='$start'>").summary)
    }

    /** WebNovel's phone site has no link from a chapter to its novel, and names a cover that is gone. */
    @Test
    fun webNovelsPhoneSiteGivesThePageAndTheCover() {
        val chapter = "https://m.webnovel.com/book/22/60"
        assertEquals("https://m.webnovel.com/book/22", novelLink(Jsoup.parse("<a href='/book/22/61'>Next chapter</a>", chapter), chapter))
        val page = novelPage("<html><head><meta property='og:image' content='https://book-pic.webnovel.com/bookcover/22/300/300.jpg'></head><body></body></html>", "https://m.webnovel.com/book/lantern_22")
        assertEquals("https://book-pic.webnovel.com/bookcover/22?imageMogr2/thumbnail/600x", page.covers.first())
    }

    @Test
    fun picturesOfOneSiteAreToldFromThoseOfOthers() {
        assertTrue(onSameSite("https://img.example.com/a.jpg", "https://www.example.com/novel/1"))
        assertTrue(onSameSite("https://example.com/a.jpg", "https://m.example.com/novel/1"))
        assertTrue(onSameSite("https://img.example.co.uk/a.jpg", "https://www.example.co.uk/novel/1"))
        assertTrue(onSameSite("https://img.abc.com/a.jpg", "https://abc.com/novel/1"))
        assertFalse(onSameSite("https://bank.example/a.jpg", "https://novels.example/1"))
        assertFalse(onSameSite("https://other.co.uk/a.jpg", "https://example.co.uk/1"))
        assertFalse(onSameSite("https://notexample.com/a.jpg", "https://example.com/1"))
    }
}
