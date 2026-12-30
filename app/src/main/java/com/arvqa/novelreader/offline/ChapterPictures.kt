package com.arvqa.novelreader.offline

import com.arvqa.novelreader.NovelReaderApp
import com.arvqa.novelreader.adblock.FilterRequest
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.extract.ReaderBlock
import com.arvqa.novelreader.novels.downloadPicture
import java.io.File
import java.security.MessageDigest

/** A chapter with more pictures than this keeps the first ones on the phone. */
private const val MAX_PICTURES = 100

/**
 * The pictures of the chapters saved in [dir]: a folder for each chapter, with a file for each picture, named by
 * hashes of their addresses. [fetch] gets the picture at an address for the page that shows it, or null.
 * The methods read and write files, so call them off the main thread.
 */
class ChapterPictures(private val dir: File, private val fetch: (address: String, page: String) -> ByteArray?) {
    /** Keeps the pictures of [chapter] that aren't here yet. One that can't be had is left out, as the text can still be read. */
    fun save(chapter: Chapter) {
        for (picture in chapter.blocks.filterIsInstance<ReaderBlock.Picture>().distinct().take(MAX_PICTURES)) {
            val file = file(chapter.url, picture.url)
            if (file.exists()) continue
            val bytes = runCatching { fetch(picture.url, chapter.url) }.getOrNull() ?: continue
            file.parentFile?.mkdirs()
            runCatching { file.writeBytes(bytes) }.onFailure { file.delete() }
        }
    }

    /** How large the pictures of the chapter at [url] are in all. */
    fun size(url: String): Long = folder(url).listFiles().orEmpty().sumOf { it.length() }

    /** The picture at [address] of the chapter at [url], or null when it isn't on the phone. */
    fun get(url: String, address: String): ByteArray? = file(url, address).takeIf { it.exists() }?.let { runCatching { it.readBytes() }.getOrNull() }

    /** Keeps the pictures of the chapter at [from] for its new address [to] too. */
    fun copy(from: String, to: String) {
        val folder = folder(from).takeIf { it.exists() && folder(to) != it } ?: return
        runCatching { folder.copyRecursively(folder(to), overwrite = true) }
    }

    fun delete(url: String) {
        folder(url).deleteRecursively()
    }

    private fun folder(url: String) = File(dir, "pictures/" + hash(normalizeUrl(url)))

    private fun file(url: String, address: String) = File(folder(url), hash(address))

    private fun hash(address: String) = MessageDigest.getInstance("SHA-256").digest(address.toByteArray()).joinToString("") { "%02x".format(it) }
}

/** The picture at [address] that the page at [page] shows, or null when the filter lists name it, as an ad. Blocks, and throws when it can't be had. */
fun NovelReaderApp.fetchPicture(address: String, page: String): ByteArray? =
    if (filterEngine?.shouldBlock(FilterRequest(address, page, "image")) == true) null else downloadPicture(this, address, page)
