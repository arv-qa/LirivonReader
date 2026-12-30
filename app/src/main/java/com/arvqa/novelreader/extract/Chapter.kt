package com.arvqa.novelreader.extract

sealed interface ExtractionResult {
    data class Success(val chapter: Chapter) : ExtractionResult
    data class LowConfidence(val chapter: Chapter, val reason: String) : ExtractionResult
    data class Failed(val reason: String) : ExtractionResult
}

/** The chapter as far as it could be read, or null. */
val ExtractionResult.chapterOrNull: Chapter?
    get() = when (this) {
        is ExtractionResult.Success -> chapter
        is ExtractionResult.LowConfidence -> chapter
        is ExtractionResult.Failed -> null
    }

data class Chapter(
    val url: String,
    val novelTitle: String?,
    val chapterTitle: String?,
    val blocks: List<ReaderBlock>,
    val prevUrl: String?,
    val nextUrl: String?,
) {
    /** The first text from the block [index] on, as that may be a picture, or null when there is none. */
    fun textFrom(index: Int): String? = blocks.drop(index).firstOrNull { it.text.isNotEmpty() }?.text
}

/** A part of a chapter. Those without words have an empty [text]. */
sealed interface ReaderBlock {
    val text: String

    /** [styles] are its parts in italics or bold. */
    data class Paragraph(override val text: String, val styles: List<Styled> = emptyList()) : ReaderBlock
    data class Heading(override val text: String) : ReaderBlock

    /** The picture at the web address [url], which its page describes as [alt]. */
    data class Picture(val url: String, val alt: String) : ReaderBlock {
        override val text get() = ""
    }

    /** The line between two scenes. */
    data object Break : ReaderBlock {
        override val text get() = ""
    }

    /** A table with words, such as a character's stats. Each row is its cells. */
    data class Table(val rows: List<List<String>>) : ReaderBlock {
        override val text = rows.joinToString("\n") { it.joinToString(", ") }
    }
}

/** The characters from [start] until [end] of a paragraph, in italics, bold or both. */
data class Styled(val start: Int, val end: Int, val italic: Boolean, val bold: Boolean)
