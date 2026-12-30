package com.arvqa.novelreader.books

import java.io.File
import java.io.IOException
import java.net.CookieManager
import java.net.HttpURLConnection
import java.net.URL

/** Linked books not kept on the phone, and converted ones, take up at most this much; see [toClear]. */
const val MAX_LINKED_BYTES = 500L * 1024 * 1024

private const val MAX_REDIRECTS = 10

/** The web address in [text], which may have words around it as share menus add, or null when there is none. */
internal fun linkIn(text: String): String? {
    Regex("""https?://\S+""", RegexOption.IGNORE_CASE).find(text)?.let { return it.value }
    val address = text.trim()
    return if (address.contains('.') && address.none { it.isWhitespace() } && !address.contains("://")) "https://$address" else null
}

/**
 * Where the file behind [link] downloads from. Google Drive, Dropbox and OneDrive share links
 * open a page about the file instead, so they are changed to ask for the file itself.
 */
internal fun downloadAddress(link: String): String {
    val address = link.substringBefore('#')
    val host = address.substringAfter("://").substringBefore('/').substringBefore('?').lowercase()
    fun isAt(site: String) = host == site || host.endsWith(".$site")
    return when {
        host == "drive.google.com" -> {
            val id = (Regex("""/file/(?:u/\d+/)?d/([\w-]+)""").find(address) ?: Regex("""[?&]id=([\w-]+)""").find(address))
                ?.groupValues?.get(1) ?: return link
            // Older files are shared with a key as well.
            val key = Regex("""[?&](resourcekey=[\w-]+)""").find(address)?.let { "&" + it.groupValues[1] }.orEmpty()
            "https://drive.usercontent.google.com/download?id=$id&export=download$key"
        }
        isAt("dropbox.com") -> with(address, "dl")
        isAt("1drv.ms") || isAt("onedrive.live.com") || isAt("sharepoint.com") -> with(address, "download")
        else -> link
    }
}

/** [address] with [option] set to 1. */
private fun with(address: String, option: String): String {
    val rest = address.substringAfter('?', "").split('&').filter { it.isNotEmpty() && !it.startsWith("$option=") }
    return address.substringBefore('?') + "?" + (rest + "$option=1").joinToString("&")
}

/** Whether a web page's download is a book, by its [type], its [disposition] header or its [url]. */
internal fun isBookDownload(url: String, disposition: String?, type: String?): Boolean =
    type?.substringBefore(';')?.trim()?.lowercase() in BOOK_TYPES ||
        BOOK_ENDINGS.any { Regex("""\Q$it\E(?![\w.])""", RegexOption.IGNORE_CASE).containsMatchIn(disposition.orEmpty()) } ||
        isBookName(url.substringBefore('?').substringBefore('#'))

/** The types that web sites and file apps give the kinds of file that Books reads. */
internal val BOOK_TYPES = listOf(
    EPUB_TYPE, "application/pdf",
    "application/x-mobipocket-ebook", "application/vnd.amazon.ebook", "application/vnd.amazon.mobi8-ebook",
    "application/x-fictionbook+xml", "application/x-fictionbook", "application/vnd.comicbook+zip", "application/x-cbz",
)

private val BOOK_ENDINGS = listOf(".epub", ".pdf", ".mobi", ".prc", ".azw", ".azw3", ".kfx", ".azw8", ".fb2", ".fb2.zip", ".cbz")

internal fun isBookName(name: String): Boolean = BOOK_ENDINGS.any { name.endsWith(it, ignoreCase = true) }

/** The file [name] without its ending, for a book that doesn't say its title. */
internal fun titleFrom(name: String): String =
    BOOK_ENDINGS.filter { name.endsWith(it, ignoreCase = true) }.maxByOrNull { it.length }?.let { name.dropLast(it.length) } ?: name

/** What an .acsm file has near its start. Adobe's program downloads the copy-protected book with it. */
internal const val ADOBE_TICKET = "<fulfillmentToken"

internal enum class Answer { File, WebPage, Error }

/** What a site answered to a download, by its [status] code, content [type] and first bytes. */
internal fun answer(status: Int, type: String?, start: ByteArray): Answer = when {
    status == 401 || status == 403 -> Answer.WebPage // The site wants the reader to sign in.
    status !in 200..299 -> Answer.Error
    // By its content first, as some sites call every file a web page.
    start.toString(Charsets.ISO_8859_1).let { it.startsWith("PK") || it.startsWith("%PDF-") || it.startsWith("BOOKMOBI", 60) || it.contains("<FictionBook") || it.contains(ADOBE_TICKET) } -> Answer.File
    type.orEmpty().contains("html", ignoreCase = true) || startsLikeMarkup(start) -> Answer.WebPage
    else -> Answer.File // Refused later, when it is opened.
}

/**
 * Asks for [address] as the web pages do, with its [agent] and [cookies], and goes where the
 * site sends it. Some sites give a picture only to a [page] of theirs. Android allows only https here,
 * as it does in web pages.
 */
internal fun connect(address: String, agent: String, page: String? = null, cookies: (url: String) -> String?): HttpURLConnection {
    // Some sites give a cookie on the way and refuse the file without it.
    val given = CookieManager()
    var url = secure(address)
    repeat(MAX_REDIRECTS) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", agent)
            // The site alone, as browsers tell others.
            if (page != null) setRequestProperty("Referer", URL(page).let { "${it.protocol}://${it.authority}/" })
        }
        val uri = URL(url).toURI()
        val sent = listOfNotNull(cookies(url)) + given.get(uri, emptyMap())["Cookie"].orEmpty()
        if (sent.isNotEmpty()) connection.setRequestProperty("Cookie", sent.joinToString("; "))
        val next = connection.getHeaderField("Location")
        if (connection.responseCode !in 300..399 || next == null) return connection
        given.put(uri, connection.headerFields)
        connection.disconnect()
        url = secure(URL(URL(url), next).toString())
    }
    throw IOException("Too many redirects")
}

private fun secure(url: String) = url.replace(Regex("^http://", RegexOption.IGNORE_CASE), "https://")

/** A copy of a book that may be cleared, as it can be downloaded or converted again. */
internal class Cached(val file: File, val size: Long, val lastUsed: Long)

/** Which of [copies] to clear, the longest unused first, so the rest take up at most [limit]. */
internal fun toClear(copies: List<Cached>, limit: Long = MAX_LINKED_BYTES): List<Cached> {
    var total = 0L
    return copies.sortedByDescending { it.lastUsed }.filter {
        total += it.size
        total > limit
    }
}
