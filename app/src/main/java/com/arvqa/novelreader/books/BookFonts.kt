package com.arvqa.novelreader.books

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.data.Container
import org.readium.r2.shared.util.file.FileResource
import org.readium.r2.shared.util.resource.Resource

/** Fonts for Chinese, Japanese and Korean are the largest, at about 20 MB. */
private const val MAX_FONT_BYTES = 50L * 1024 * 1024

/** Where a page asks for a font. Readium's address for the book's own files, as a page may not load fonts from another. */
private const val ADDRESS = "https://readium_package/lirivon-fonts/"

/** The reader's own fonts for books. The app keeps a copy of each file, as it may be needed when the reader's is gone. */
class BookFonts(private val context: Context) {
    private val folder = fontFolder(context)

    /** The names of the files. */
    var names by mutableStateOf(namesIn(folder))
        private set

    /** Keeps a copy of the font at [uri]. Its name, or null when it isn't a font that can be used. */
    suspend fun add(uri: Uri): String? {
        val name = withContext(Dispatchers.IO) {
            // Another app reads the file for us, and may fail in any way.
            runCatching {
                val shown = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
                context.contentResolver.openInputStream(uri)!!.use { copyFont(it, shown.orEmpty(), folder) }
            }.getOrNull()
        }
        names = namesIn(folder)
        return name
    }

    fun remove(name: String) {
        File(folder, name).delete()
        names = namesIn(folder)
    }
}

private fun fontFolder(context: Context) = File(context.filesDir, "fonts")

private fun namesIn(folder: File): List<String> = folder.list().orEmpty().filter { !it.endsWith(PART) }.sortedBy { it.lowercase() }

private const val PART = ".part"

/** Copies the font [from] a file called [shown] into [folder]. The name it has there, or null when it isn't a font or is too large. */
internal fun copyFont(from: InputStream, shown: String, folder: File): String? {
    folder.mkdirs()
    val part = File.createTempFile("font", PART, folder)
    try {
        part.outputStream().use { fingerprint(from, it, MAX_FONT_BYTES) } ?: return null
        val ending = fontEnding(ByteArray(4).also { start -> part.inputStream().use { it.read(start) } }) ?: return null
        // The name goes into the page's style, so nothing in it may mean something there.
        val name = shown.substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N} _-]"), " ").trim().take(60).ifEmpty { "Font" } + ending
        return name.takeIf { part.renameTo(File(folder, name)) }
    } finally {
        part.delete()
    }
}

/** The ending for a font file that starts with [start], or null when it isn't one a page can use. */
private fun fontEnding(start: ByteArray): String? = when (String(start, Charsets.ISO_8859_1)) {
    "\u0000\u0001\u0000\u0000", "true" -> ".ttf"
    "OTTO" -> ".otf"
    else -> null
}

/** What pages call the reader's font [name], unlike any font that a book has. */
internal fun ownFamily(name: String) = FontFamily("Own $name")

/** Where a page loads the font [name] from. */
internal fun addressOf(name: String): Url = AbsoluteUrl(ADDRESS + Uri.encode(name))!!

/** The reader's fonts as files that an open book has. */
internal class FontFiles(context: Context) : Container<Resource> {
    private val folder = fontFolder(context)

    override val entries: Set<Url> = emptySet()

    /** Only for the fonts there are, as a book can ask for any address. */
    override fun get(url: Url): Resource? {
        val address = url.toString()
        if (!address.startsWith(ADDRESS)) return null
        val name = Uri.decode(address.removePrefix(ADDRESS))
        return if (name in namesIn(folder)) FileResource(File(folder, name)) else null
    }

    override fun close() = Unit
}
