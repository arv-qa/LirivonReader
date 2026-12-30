package com.arvqa.novelreader.reader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.arvqa.novelreader.extract.Styled

/** Where [query] was found: the block it is in and where it starts in the block's text. */
data class FindMatch(val block: Int, val start: Int)

/** Every place [query] appears in [texts], ignoring case, in reading order. */
internal fun findMatches(texts: List<String>, query: String): List<FindMatch> {
    if (query.isEmpty()) return emptyList()
    return texts.flatMapIndexed { block, text ->
        generateSequence(text.indexOf(query, ignoreCase = true).takeIf { it >= 0 }) { previous ->
            text.indexOf(query, previous + query.length, ignoreCase = true).takeIf { it >= 0 }
        }.map { FindMatch(block, it) }.toList()
    }
}

/**
 * [text] of block [block] in its [styles], with its [marks] (saved highlights) in their colours, then its
 * matches shaded in [shade], and the [current] match in [currentShade].
 */
internal fun highlightMatches(
    text: String,
    block: Int,
    matches: List<FindMatch>,
    length: Int,
    current: FindMatch?,
    shade: Color,
    currentShade: Color,
    marks: List<Pair<IntRange, Color>> = emptyList(),
    styles: List<Styled> = emptyList(),
): AnnotatedString = buildAnnotatedString {
    append(text)
    styles.forEach { addStyle(SpanStyle(fontStyle = if (it.italic) FontStyle.Italic else null, fontWeight = if (it.bold) FontWeight.Bold else null), it.start, it.end) }
    marks.forEach { (range, color) -> addStyle(SpanStyle(background = color), range.first, range.last + 1) }
    matches.forEach { match ->
        if (match.block == block) {
            addStyle(SpanStyle(background = if (match == current) currentShade else shade), match.start, match.start + length)
        }
    }
}
