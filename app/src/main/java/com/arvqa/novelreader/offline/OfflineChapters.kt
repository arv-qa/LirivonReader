package com.arvqa.novelreader.offline

import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.extract.ReaderBlock
import com.arvqa.novelreader.extract.Styled
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.security.MessageDigest

/** A chapter saved for reading offline, as the Library lists it. */
data class SavedChapter(val url: String, val novelTitle: String?, val chapterTitle: String?, val savedAt: Long)

/**
 * Chapters the reader saved to read offline, one text file each in the folder that
 * [find] gives, named by a hash
 * of the chapter's normalized address. Nothing is saved unless the reader asks. The
 * methods read and write files, so call them off the main thread.
 */
class OfflineChapters(fetchPicture: (address: String, page: String) -> ByteArray? = { _, _ -> null }, find: () -> File) {
    private val dir by lazy(find)
    private val pictures by lazy { ChapterPictures(dir, fetchPicture) }
    private val list = MutableStateFlow<List<SavedChapter>>(emptyList())

    /** The saved chapters, newest first, once [load] has read them. */
    val saved: StateFlow<List<SavedChapter>> = list

    fun load() {
        list.value = dir.listFiles().orEmpty()
            .mapNotNull { file -> runCatching { decodeChapter(file.readText()) }.getOrNull()?.let { (chapter, at) -> saved(chapter, at) } }
            .sortedByDescending { it.savedAt }
    }

    fun isSaved(url: String): Boolean = list.value.any { normalizeUrl(it.url) == normalizeUrl(url) }

    fun save(chapter: Chapter, now: Long = System.currentTimeMillis()) {
        write(chapter, now)
        pictures.save(chapter)
    }

    private fun write(chapter: Chapter, now: Long) {
        dir.mkdirs()
        fileFor(chapter.url).writeText(encodeChapter(chapter, now))
        list.value = listOf(saved(chapter, now)) + list.value.filter { normalizeUrl(it.url) != normalizeUrl(chapter.url) }
    }

    fun get(url: String): Chapter? =
        fileFor(url).takeIf { it.exists() }?.let { runCatching { decodeChapter(it.readText()) }.getOrNull()?.first }

    /** The picture at [address] of the saved chapter at [url], or null when it isn't saved. */
    fun picture(url: String, address: String): ByteArray? = pictures.get(url, address)

    /** Keeps the saved chapters under their new addresses. [moves] has those by the old ones, normalized. */
    fun move(moves: Map<String, String>) {
        for (old in list.value) {
            val to = moves[normalizeUrl(old.url)] ?: continue
            pictures.copy(old.url, to)
            write((get(old.url) ?: continue).movedTo(to), old.savedAt)
            remove(listOf(old.url))
        }
    }

    fun remove(urls: Collection<String>) {
        urls.forEach {
            fileFor(it).delete()
            pictures.delete(it)
        }
        val removed = urls.map(::normalizeUrl).toSet()
        list.value = list.value.filter { normalizeUrl(it.url) !in removed }
    }

    private fun saved(chapter: Chapter, at: Long) = SavedChapter(chapter.url, chapter.novelTitle, chapter.chapterTitle, at)

    private fun fileFor(url: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(normalizeUrl(url).toByteArray())
        return File(dir, hash.joinToString("") { "%02x".format(it) } + ".txt")
    }
}

/** The saved chapter at its novel's new address [to], normalized, where the chapters beside it moved along when only its folder changed. */
internal fun Chapter.movedTo(to: String): Chapter {
    val from = normalizeUrl(url)
    if (from == to) return this
    fun folder(address: String) = address.removeSuffix("/").substringBeforeLast('/') + "/"
    val (old, new) = folder(from) to folder(to)
    fun link(address: String?) =
        if (address != null && from.removePrefix(old) == to.removePrefix(new) && normalizeUrl(address).startsWith(old)) new + normalizeUrl(address).removePrefix(old) else address
    return copy(url = to, prevUrl = link(prevUrl), nextUrl = link(nextUrl))
}

/*
 * A saved chapter is lines: a format version, the address, novel title, chapter title,
 * previous and next addresses, the time saved, then one line per block, "P " for a
 * paragraph and "H " for a heading. The extractor leaves no line breaks in any of them,
 * and an empty line stands for a missing title or address.
 *
 * Since version 9.6.0, which older ones read without these: after a paragraph, "S " and its
 * parts in italics or bold, as in "S i0-5,b7-9"; "I " for a picture's address, a tab and its
 * description; "B" for the line between scenes; "T " for a table's first row and "R " for each
 * further one, with tabs between the cells.
 */
private const val FORMAT = "novelreader-chapter 1"

internal fun encodeChapter(chapter: Chapter, savedAt: Long): String {
    val header = listOf(
        FORMAT, chapter.url, chapter.novelTitle.orEmpty(), chapter.chapterTitle.orEmpty(),
        chapter.prevUrl.orEmpty(), chapter.nextUrl.orEmpty(), savedAt.toString(),
    )
    val blocks = chapter.blocks.flatMap {
        when (it) {
            is ReaderBlock.Paragraph -> listOfNotNull("P " + oneLine(it.text), if (it.styles.isEmpty()) null else "S " + it.styles.joinToString(",", transform = ::encodeStyle))
            is ReaderBlock.Heading -> listOf("H " + oneLine(it.text))
            is ReaderBlock.Picture -> listOf("I " + oneLine(it.url) + "\t" + oneLine(it.alt))
            is ReaderBlock.Break -> listOf("B")
            is ReaderBlock.Table -> it.rows.mapIndexed { i, row -> (if (i == 0) "T " else "R ") + row.joinToString("\t") { cell -> oneLine(cell).replace('\t', ' ') } }
        }
    }
    return (header.map(::oneLine) + blocks).joinToString("\n")
}

/** The chapter and the time it was saved, or null when [text] is not a saved chapter. */
internal fun decodeChapter(text: String): Pair<Chapter, Long>? {
    val lines = text.split('\n')
    if (lines.size < 7 || lines[0] != FORMAT) return null
    val savedAt = lines[6].toLongOrNull() ?: return null
    val blocks = mutableListOf<ReaderBlock>()
    for (line in lines.drop(7)) {
        val rest = line.drop(2)
        val last = blocks.lastOrNull()
        when {
            line.startsWith("P ") -> blocks += ReaderBlock.Paragraph(rest)
            line.startsWith("S ") && last is ReaderBlock.Paragraph -> blocks[blocks.lastIndex] = last.copy(styles = rest.split(',').mapNotNull { decodeStyle(it, last.text.length) })
            line.startsWith("H ") -> blocks += ReaderBlock.Heading(rest)
            line.startsWith("I ") -> blocks += ReaderBlock.Picture(rest.substringBefore('\t'), rest.substringAfter('\t', ""))
            line == "B" -> blocks += ReaderBlock.Break
            line.startsWith("T ") -> blocks += ReaderBlock.Table(listOf(rest.split('\t')))
            line.startsWith("R ") && last is ReaderBlock.Table -> blocks[blocks.lastIndex] = ReaderBlock.Table(last.rows + listOf(rest.split('\t')))
        }
    }
    val chapter = Chapter(
        url = lines[1],
        novelTitle = lines[2].ifEmpty { null },
        chapterTitle = lines[3].ifEmpty { null },
        blocks = blocks,
        prevUrl = lines[4].ifEmpty { null },
        nextUrl = lines[5].ifEmpty { null },
    )
    return chapter to savedAt
}

private fun encodeStyle(part: Styled) = (if (part.italic) "i" else "") + (if (part.bold) "b" else "") + "${part.start}-${part.end}"

/** The part that [text] says, or null when a paragraph of [length] characters has no such part. */
private fun decodeStyle(text: String, length: Int): Styled? {
    val (names, start, end) = STYLE.matchEntire(text)?.destructured ?: return null
    return Styled(start.toInt(), end.toInt(), italic = 'i' in names, bold = 'b' in names).takeIf { it.start < it.end && it.end <= length }
}

private val STYLE = Regex("(i?b?)(\\d{1,9})-(\\d{1,9})")

private fun oneLine(text: String) = text.replace('\n', ' ').replace('\r', ' ')
