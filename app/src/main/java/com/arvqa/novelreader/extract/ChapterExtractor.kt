package com.arvqa.novelreader.extract

import com.arvqa.novelreader.data.isWebUrl
import com.arvqa.novelreader.data.webNovelAddress
import com.arvqa.novelreader.data.webNovelChapter
import com.arvqa.novelreader.data.webNovelNames
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeFilter
import org.jsoup.select.NodeFilter.FilterResult
import org.jsoup.select.NodeTraversor

/** Pages longer than this aren't read, as that could freeze the app or run it out of memory. */
const val MAX_PAGE_CHARS = 5_000_000

/**
 * Turns a page's rendered HTML into a [Chapter]. Blogger pages (the target sites) use
 * the Blogger rule, and infinite readers such as wtr-lab the chapter-block rule; other
 * pages fall back to the element holding the most paragraph text.
 */
object ChapterExtractor {

    /**
     * [siteSelector] is where the reader showed the chapter text is on this site. It comes
     * first, inside the page's current chapter block when there is one, and the other
     * rules are used when it finds nothing.
     */
    fun extract(html: String, url: String, siteSelector: String? = null): ExtractionResult {
        if (html.length > MAX_PAGE_CHARS) return ExtractionResult.Failed("This page is too long for Reader Mode")
        return extract(Jsoup.parse(html, url), url, siteSelector)
    }

    /** The same for a page parsed already. It takes elements out of [doc]. */
    fun extract(doc: Document, url: String, siteSelector: String? = null): ExtractionResult {
        doc.select(STRIPPED).remove()
        val blogger = isBlogger(doc, url)
        val block = chapterBlock(doc, url)
        val content = siteContent(doc, block?.element, siteSelector)
            ?: (if (blogger) doc.selectFirst(".post-body") else null)
            ?: block?.let { it.element.selectFirst(".chapter-body") ?: it.element }
            ?: densestElement(doc)
            ?: return ExtractionResult.Failed("No chapter text found on this page")
        if (blogger) content.select(BLOGGER_REMOVE).remove()

        val prev = chapterLink(doc, content, PREV_LATIN, PREV_CJK, "prev", if (blogger) "#blog-pager-older-link a" else null)
        val next = chapterLink(doc, content, NEXT_LATIN, NEXT_CJK, "next", if (blogger) "#blog-pager-newer-link a" else null)
        val prevUrl = block?.prevUrl ?: prev?.absUrl("href")?.takeIf(::isWebUrl)
        val nextUrl = block?.nextUrl ?: next?.absUrl("href")?.takeIf(::isWebUrl)
        // Chapter links inside the text become the Reader's own buttons.
        listOfNotNull(prev, next).filter { it.parents().contains(content) }.forEach { it.remove() }
        val novelTitle = webNovelNames(doc.title())?.first
            ?: text(doc, if (blogger) ".header-widget h1, #header h1" else null)
            ?: doc.selectFirst("meta[property=og:site_name]")?.attr("content")?.ifBlank { null }
        val chapterTitle = block?.title
            ?: text(doc, if (blogger) ".post-title, h1.entry-title" else "h1")
            ?: doc.title().ifBlank { null }
        val blocks = withoutRepeats(blocks(content), chapterTitle)
        val chapter = Chapter(
            url = url,
            novelTitle = novelTitle,
            chapterTitle = chapterTitle,
            blocks = blocks,
            prevUrl = prevUrl,
            nextUrl = nextUrl,
        )
        val paragraphs = blocks.filterIsInstance<ReaderBlock.Paragraph>()
        val length = paragraphs.sumOf { it.text.length }
        return when {
            paragraphs.isEmpty() -> ExtractionResult.Failed("No chapter text found on this page")
            length >= MIN_TEXT && paragraphs.size >= MIN_PARAGRAPHS -> ExtractionResult.Success(chapter)
            else -> ExtractionResult.LowConfidence(chapter, "Only ${paragraphs.size} short paragraphs found")
        }
    }

    /**
     * How [extract] reads the page, for a bad-extraction report: the rule it uses, the
     * result, whether it found chapter links, and the five elements holding the most text.
     * It names elements by tag, id and classes only, so no page text goes in a report.
     */
    fun outline(html: String, url: String, siteSelector: String? = null): String {
        val result = extract(html, url, siteSelector)
        if (html.length > MAX_PAGE_CHARS) return "Result: page too long, ${html.length} characters"
        val doc = Jsoup.parse(html, url)
        doc.select(STRIPPED).remove()
        val rule = when {
            siteContent(doc, chapterBlock(doc, url)?.element, siteSelector) != null -> "Site pick ($siteSelector)"
            isBlogger(doc, url) && doc.selectFirst(".post-body") != null -> "Blogger"
            chapterBlock(doc, url) != null -> "Chapter block"
            else -> "Densest element"
        }
        val chapter = result.chapterOrNull
        val paragraphs = chapter?.blocks?.filterIsInstance<ReaderBlock.Paragraph>().orEmpty()
        val reason = (result as? ExtractionResult.LowConfidence)?.reason ?: (result as? ExtractionResult.Failed)?.reason
        val candidates = textScores(doc).entries.sortedByDescending { it.value }.take(5)
        return buildString {
            appendLine("Rule: $rule")
            appendLine("Result: ${result::class.simpleName}${reason?.let { " ($it)" }.orEmpty()}")
            appendLine("Paragraphs: ${paragraphs.size}, ${paragraphs.sumOf { it.text.length }} characters")
            appendLine("Previous link: ${if (chapter?.prevUrl != null) "found" else "none"}, next link: ${if (chapter?.nextUrl != null) "found" else "none"}")
            appendLine("Elements with the most text (score):")
            candidates.forEach { (el, score) -> appendLine("- ${path(el)} ($score)") }
        }.trimEnd()
    }

    /** The element [selector] finds, in [block] first, or null; a selector Jsoup can't read finds nothing. */
    private fun siteContent(doc: Document, block: Element?, selector: String?): Element? {
        if (selector.isNullOrBlank()) return null
        return runCatching { block?.selectFirst(selector) ?: doc.selectFirst(selector) }.getOrNull()
            ?.takeIf { it.text().isNotBlank() }
    }

    /** [el] and up to three ancestors as `tag#id.class`, outermost first. */
    private fun path(el: Element): String =
        (el.parents().take(3).reversed() + el).joinToString(" > ") { e ->
            e.tagName() + (if (e.id().isEmpty()) "" else "#" + e.id()) + e.classNames().take(3).joinToString("") { ".$it" }
        }

    private fun isBlogger(doc: Document, url: String): Boolean =
        url.substringAfter("://").substringBefore('/').endsWith(".blogspot.com") ||
            doc.selectFirst("meta[name=generator]")?.attr("content").equals("blogger", ignoreCase = true)

    private class ChapterBlock(val element: Element, val prevUrl: String?, val nextUrl: String?, val title: String? = null)

    /**
     * The `#chapter-N` element of a page whose address ends in `chapter-N`. Infinite readers
     * such as wtr-lab hold the next chapters on the same page, and mark chapter changes with
     * buttons, not links, so the chapter links are the address with N - 1 and N + 1. Next is
     * offered only when the page already holds chapter N + 1, so the last chapter has none.
     */
    private fun chapterBlock(doc: Document, url: String): ChapterBlock? {
        val match = CHAPTER_URL.find(url) ?: return webNovelBlock(doc, url)
        val number = match.groupValues[1].toIntOrNull() ?: return null
        val element = doc.getElementById("chapter-$number") ?: return null
        fun urlFor(n: Int) = url.replaceRange(match.groups[1]!!.range, n.toString())
        return ChapterBlock(
            element = element,
            prevUrl = if (number > 1) urlFor(number - 1) else null,
            nextUrl = if (doc.getElementById("chapter-${number + 1}") != null) urlFor(number + 1) else null,
        )
    }

    /**
     * The chapter at [url] on WebNovel, whose pages take in the next chapters as the reader scrolls and change
     * their address to the one on the screen. A chapter's title is above its text, in the same element.
     */
    private fun webNovelBlock(doc: Document, url: String): ChapterBlock? {
        val number = webNovelChapter(url) ?: return null
        val element = doc.getElementById("content-$number") ?: return null
        val chapters = doc.select("[id^=content-]").map { it.id().removePrefix("content-") }
        val at = chapters.indexOf(number)
        fun urlFor(n: String) = "${webNovelAddress(url)!!.substringBeforeLast('/')}/$n"
        return ChapterBlock(
            element = element,
            prevUrl = chapters.getOrNull(at - 1)?.let(::urlFor),
            nextUrl = chapters.getOrNull(at + 1)?.let(::urlFor),
            title = element.parents().firstNotNullOfOrNull { it.selectFirst("h1") }?.text()?.ifBlank { null },
        )
    }

    private fun text(doc: Document, selector: String?): String? =
        selector?.let { doc.selectFirst(it)?.text()?.ifBlank { null } }

    /**
     * The element holding the most chapter text. Each text block (a block element with no
     * block inside it, such as a <p> or a one-line <div>) adds its text, less its link text,
     * to the parent and half of it to the grandparent of its paragraph: the block with any
     * wrappers that hold only it, as on webnovel, where each <p> sits in two <div>s. So
     * paragraphs count whatever tag marks them and however they are wrapped. A block that
     * splits its text with <br> holds the paragraphs itself, so it keeps its own text and
     * its parent gets the half.
     */
    private fun densestElement(doc: Document): Element? =
        textScores(doc).maxByOrNull { it.value }?.key?.takeIf { it.text().isNotBlank() }

    /** Whether [element] has exactly one block directly inside. Stops at the second, as a chapter can hold thousands. */
    private fun holdsOneBlock(element: Element): Boolean =
        generateSequence<Element>(element.firstElementChild()) { it.nextElementSibling() }.filter { it.isBlock }.take(2).count() == 1

    /** Each element's text score, as [densestElement] counts it. */
    private fun textScores(doc: Document): Map<Element, Int> {
        val scores = LinkedHashMap<Element, Int>()
        fun add(el: Element?, score: Int) {
            if (el != null && score > 0) scores[el] = (scores[el] ?: 0) + score
        }
        for (el in doc.body().select("*")) {
            if (!el.isBlock || el.children().any { it.isBlock }) continue
            val length = el.text().length - el.select("a").sumOf { it.text().length }
            if (el.selectFirst("br") != null) {
                add(el, length)
                add(el.parent(), length / 2)
            } else {
                var paragraph = el
                while (paragraph.parent()?.let { it !== doc.body() && holdsOneBlock(it) } == true) {
                    paragraph = paragraph.parent()!!
                }
                add(paragraph.parent(), length)
                add(paragraph.parent()?.parent(), length / 2)
            }
        }
        return scores
    }

    /**
     * Splits [content] into blocks at block elements and line breaks: novel blogs mark
     * paragraphs with either. Text with its italics and bold, headings, pictures, tables and
     * the lines between scenes survive.
     */
    private fun blocks(content: Element): List<ReaderBlock> {
        val blocks = mutableListOf<ReaderBlock>()
        val line = StyledLine()
        // The style of the element being read, after those of the elements around it.
        val styles = ArrayDeque(listOf(0))
        fun flush() {
            line.take()?.let { blocks += it }
        }
        NodeTraversor.filter(object : NodeFilter {
            override fun head(node: Node, depth: Int): FilterResult {
                if (node is TextNode) line.append(node.text(), styles.last())
                if (node !is Element) return FilterResult.CONTINUE
                val table = if (node.tagName() == "table") tableIn(node) else null
                if (node.tagName() == "br" || node.isBlock) flush()
                if (table != null) {
                    node.selectFirst("caption")?.text()?.ifBlank { null }?.let { blocks += ReaderBlock.Paragraph(it) }
                    blocks += table
                    return FilterResult.SKIP_ENTIRELY
                }
                styles += styleOf(node, styles.last())
                when (node.tagName()) {
                    "hr" -> blocks += ReaderBlock.Break
                    // WordPress shows emoji as pictures.
                    "img" -> if (node.classNames().any { it == "emoji" || it == "wp-smiley" }) line.append(node.attr("alt"), styles.last()) else pictureIn(node)?.let {
                        flush()
                        blocks += it
                    }
                }
                return FilterResult.CONTINUE
            }

            override fun tail(node: Node, depth: Int): FilterResult {
                if (node !is Element) return FilterResult.CONTINUE
                styles.removeLast()
                if (node.tagName() in HEADINGS) line.take()?.let { blocks += ReaderBlock.Heading(it.text) } else if (node.isBlock) flush()
                return FilterResult.CONTINUE
            }
        }, content)
        flush()
        return blocks
    }

    /** The text of a paragraph as it is read, with the style of each character. */
    private class StyledLine {
        private val text = StringBuilder()
        private val styles = StringBuilder()

        /** Adds [more], with every run of white space as one space. */
        fun append(more: String, style: Int) = more.forEach {
            val space = it in " \t\n\u000B\u000C\r"
            if (space && text.lastOrNull() == ' ') return@forEach
            text.append(if (space) ' ' else it)
            styles.append(style.toChar())
        }

        /** The paragraph read so far, or null when it has no text, and starts the next one. */
        fun take(): ReaderBlock.Paragraph? {
            val from = text.indexOfFirst { !it.isWhitespace() }
            val to = text.indexOfLast { !it.isWhitespace() } + 1
            val paragraph = if (from < 0) null else ReaderBlock.Paragraph(text.substring(from, to), stylesIn(from, to))
            text.clear()
            styles.clear()
            return paragraph
        }

        private fun stylesIn(from: Int, to: Int): List<Styled> = buildList {
            var start = from
            for (i in from + 1..to) {
                if (i < to && styles[i] == styles[start]) continue
                val style = styles[start].code
                if (style != 0) add(Styled(start - from, i - from, italic = style and ITALIC != 0, bold = style and BOLD != 0))
                start = i
            }
        }
    }

    /** The style of the text in [element], which has the style [around] it unless it says otherwise. */
    private fun styleOf(element: Element, around: Int): Int {
        var style = when (element.tagName()) {
            "i", "em" -> around or ITALIC
            "b", "strong" -> around or BOLD
            else -> around
        }
        val css = element.attr("style")
        if (css.isEmpty()) return style
        FONT_STYLE.find(css)?.let { style = if (it.groupValues[1].lowercase() in setOf("italic", "oblique")) style or ITALIC else style and ITALIC.inv() }
        // Google Docs puts a whole text in a <b> that isn't bold.
        FONT_WEIGHT.find(css)?.let {
            val weight = it.groupValues[1]
            style = if (weight.startsWith("bold", ignoreCase = true) || (weight.toIntOrNull() ?: 0) >= 600) style or BOLD else style and BOLD.inv()
        }
        return style
    }

    /** The picture that [img] shows, or null for one too small to be part of the story, such as an icon or a site's counter. */
    private fun pictureIn(img: Element): ReaderBlock.Picture? {
        if (listOf("width", "height").any { (img.attr(it).toIntOrNull() ?: Int.MAX_VALUE) <= SMALL_PICTURE }) return null
        // Pages that load pictures late hold a stand-in until then.
        val url = PICTURE_ADDRESSES.map(img::absUrl).firstOrNull(::isWebUrl) ?: return null
        if (url.substringBefore('?').endsWith(".svg", ignoreCase = true)) return null
        return ReaderBlock.Picture(url, img.attr("alt").replace(WHITESPACE, " ").trim())
    }

    /** What [table] holds, or null when it has one column, or only lays out the page around the text. */
    private fun tableIn(table: Element): ReaderBlock.Table? {
        if (table.selectFirst("table table, img") != null) return null
        val rows = table.select("tr").map { row -> row.children().filter { it.tagName() == "td" || it.tagName() == "th" }.map { it.text() } }.filter { row -> row.any { it.isNotBlank() } }
        if (rows.none { it.size > 1 } || rows.any { row -> row.any { it.length > MAX_CELL } }) return null
        return ReaderBlock.Table(rows)
    }

    /**
     * [blocks] without the chapter title at the top, which the Reader already shows, and
     * without a long paragraph seen before: pages that hold the text twice, such as a
     * hidden phone copy, would otherwise show it twice. Short lines such as "***" may repeat.
     * Lines between scenes stay only where there is a scene on both sides.
     */
    internal fun withoutRepeats(blocks: List<ReaderBlock>, chapterTitle: String?): List<ReaderBlock> {
        val seen = HashSet<String>()
        val first = blocks.indexOfFirst { it.text.isNotEmpty() }
        var repeating = false
        val kept = mutableListOf<ReaderBlock>()
        blocks.forEachIndexed { i, block ->
            val text = block.text
            val keep = when {
                i == first && text.equals(chapterTitle, ignoreCase = true) -> false
                text.isEmpty() -> !repeating && !(block == ReaderBlock.Break && (kept.isEmpty() || kept.last() == ReaderBlock.Break))
                text.length < MIN_REPEAT -> true
                else -> seen.add(text).also { repeating = !it }
            }
            if (keep) kept += block
        }
        return kept.dropLastWhile { it == ReaderBlock.Break }
    }

    /**
     * A link whose text reads as the next or previous chapter, inside the content first,
     * then anywhere on the page, then rel=next/prev, then the [fallback] selector.
     */
    private fun chapterLink(doc: Document, content: Element, latin: Regex, cjk: List<String>, rel: String, fallback: String?): Element? {
        fun matches(a: Element): Boolean {
            val text = a.text().lowercase().trim { it.isWhitespace() || it in ARROWS }
            // A long text is no label, and slow to match.
            return (text.length <= MAX_LINK && text.matches(latin)) || cjk.any { text.startsWith(it) }
        }
        return content.select("a[href]").firstOrNull(::matches)
            ?: doc.select("a[href]").firstOrNull(::matches)
            ?: doc.selectFirst("a[rel=$rel][href], link[rel=$rel][href]")
            ?: fallback?.let { doc.selectFirst(it) }
    }

    private const val MIN_TEXT = 500
    private const val MIN_PARAGRAPHS = 5
    private const val MIN_REPEAT = 40
    private const val MAX_CELL = 200
    private const val MAX_LINK = 100
    private const val SMALL_PICTURE = 60
    private const val ITALIC = 1
    private const val BOLD = 2
    private val FONT_STYLE = Regex("font-style\\s*:\\s*(\\w+)", RegexOption.IGNORE_CASE)
    private val FONT_WEIGHT = Regex("font-weight\\s*:\\s*(\\w+)", RegexOption.IGNORE_CASE)
    private val PICTURE_ADDRESSES = listOf("data-src", "data-lazy-src", "data-original", "src")
    private const val STRIPPED = "script, style, noscript, iframe, form, button, input, select, textarea, svg, ins.adsbygoogle"
    private const val BLOGGER_REMOVE = ".post-share-buttons, .post-footer, #comments, .sidebar"
    private val CHAPTER_URL = Regex("/chapter-(\\d+)/?(?=[?#]|$)")
    private val HEADINGS = setOf("h1", "h2", "h3", "h4", "h5", "h6")
    private val WHITESPACE = Regex("\\s+")
    private const val ARROWS = "‹›«»<>←→"
    // Some sites put a long and a short label in one link, which reads as "nextnext" or "previousprev".
    private val NEXT_LATIN = Regex("(next( (chapter|page|part|episode))?\\s*)+")
    private val PREV_LATIN = Regex("(prev(ious)?( (chapter|page|part|episode))?\\s*)+")
    private val NEXT_CJK = listOf("下一章", "下一页", "다음 화", "다음화", "次へ", "次の話")
    private val PREV_CJK = listOf("上一章", "上一页", "이전 화", "이전화", "前へ", "前の話")
}
