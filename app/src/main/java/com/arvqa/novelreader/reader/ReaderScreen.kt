package com.arvqa.novelreader.reader

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.books.PictureScreen
import com.arvqa.novelreader.browser.FindBar
import com.arvqa.novelreader.data.Highlight
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.extract.ReaderBlock
import com.arvqa.novelreader.incognito.LocalMode
import com.arvqa.novelreader.library.MenuOption
import com.arvqa.novelreader.library.OptionsMenu
import com.arvqa.novelreader.library.RetractingBar
import com.arvqa.novelreader.library.percentText
import com.arvqa.novelreader.lookup.LookUp
import com.arvqa.novelreader.lookup.rememberLookUp
import com.arvqa.novelreader.settings.ReaderTheme
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.stats.ChapterText
import com.arvqa.novelreader.stats.ReadItem
import com.arvqa.novelreader.stats.readPart
import com.arvqa.novelreader.stats.ReadingStats
import com.arvqa.novelreader.stats.rememberPace
import com.arvqa.novelreader.stats.timeFor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** The usual space beside the text. */
private val MARGIN = 24.dp

/**
 * A chapter as its text and pictures, with Previous and Next at the bottom, like the mockup's
 * Reader Mode, in the font, size and colours from [settings]. Opens at [startParagraph]
 * and reports the paragraph at the top as the reader scrolls. Text selected in a
 * paragraph can be looked up or highlighted: [highlights] are this chapter's, and [onHighlight] and
 * [onRemoveHighlights] save and delete them. When Reader Mode closes, [onClose] gets the
 * text of the paragraph at the top, so the web page can scroll to it. [onReport] reports
 * text that came out wrong, [downloadButton] is the download arrow at the top, [onPickText] lets the reader show where the chapter text is
 * on the page, and [onForgetPick] forgets that place for the site; each is null when it
 * can't be used. [loadPicture] gets a picture of the chapter. What is read counts for [item] in the [stats], and [aloud] is the novel for read aloud.
 * The bar at the top goes while the reader scrolls down, and is back when they scroll up.
 * [onSettings] opens Settings. While that or Books covers the chapter, [shown] is false and the volume keys don't turn its pages.
 */
@Composable
fun ReaderScreen(
    chapter: Chapter,
    item: ReadItem,
    aloud: AloudTitle,
    stats: ReadingStats,
    loading: Boolean,
    settings: Settings,
    shown: Boolean,
    startParagraph: Int,
    onProgress: (paragraph: Int, percent: Float) -> Unit,
    onBack: () -> Unit,
    onSettings: () -> Unit,
    onClose: (chapterUrl: String, paragraphText: String) -> Unit,
    onReport: (() -> Unit)?,
    downloadButton: @Composable () -> Unit,
    onPickText: (() -> Unit)?,
    onForgetPick: (() -> Unit)?,
    onOpen: (url: String) -> Unit,
    loadPicture: suspend (address: String) -> ByteArray?,
    highlights: List<Highlight>,
    onHighlight: ((Highlight) -> Unit)?,
    onRemoveHighlights: (List<Highlight>) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Title items come before the paragraphs in the list.
    val titleItems = listOfNotNull(chapter.novelTitle, chapter.chapterTitle).size
    val listState = remember(chapter.url) { LazyListState(firstVisibleItemIndex = titleItems + startParagraph) }
    val progress by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            if (info.totalItemsCount == 0) 0f else (last + 1f) / info.totalItemsCount
        }
    }

    val current by rememberUpdatedState(chapter to listState)
    val close by rememberUpdatedState(onClose)
    DisposableEffect(Unit) {
        onDispose {
            val (last, state) = current
            val block = (state.firstVisibleItemIndex - listOfNotNull(last.novelTitle, last.chapterTitle).size).coerceAtLeast(0)
            last.textFrom(block)?.let { close(last.url, it) }
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex }.collectLatest { first ->
            delay(500) // save once scrolling settles
            onProgress((first - titleItems).coerceAtLeast(0), progress)
        }
    }

    val theme = settings.theme ?: if (LocalMode.current.dark) ReaderTheme.Dark else ReaderTheme.Sepia
    val font = settings.font.family
    val fontSize = settings.fontSizeSp
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var barAway by remember { mutableStateOf(false) }
    var picture by remember(chapter.url) { mutableStateOf<Bitmap?>(null) }
    var showTextSettings by remember { mutableStateOf(false) }

    // Find in chapter: every match is shaded, and the current one is scrolled into view.
    var finding by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var findIndex by remember { mutableIntStateOf(0) }
    val matches = remember(chapter, findQuery) { findMatches(chapter.blocks.map { it.text }, findQuery) }
    val currentMatch = matches.getOrNull(findIndex)
    LaunchedEffect(chapter.url) { findIndex = 0 }
    LaunchedEffect(currentMatch) {
        val item = titleItems + (currentMatch ?: return@LaunchedEffect).block
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == item }) listState.animateScrollToItem(item)
    }

    // Highlights: where each saved one is now, and the text selected in one paragraph.
    val texts = remember(chapter) { chapter.blocks.map { it.text } }
    val placed = remember(texts, highlights) {
        highlights.mapNotNull { h -> locateHighlight(h.block, h.start, h.end, h.text, texts)?.let { h to it } }
    }

    // Reading stats: how much of the chapter was read, and how long the rest takes.
    val chapterText = remember(chapter) { ChapterText(texts) }
    val reading by rememberUpdatedState(item)
    LaunchedEffect(chapterText, listState) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }.collectLatest { last ->
            if (last == null) return@collectLatest
            delay(500)
            val end = last - titleItems
            stats.read(chapterText.read(listState.firstVisibleItemIndex - titleItems, end, SystemClock.elapsedRealtime()))
            if (end >= texts.lastIndex) stats.finish(reading, chapter.readPart)
        }
    }
    val pace = rememberPace(stats, item)
    val left by remember(chapterText, listState, titleItems) { derivedStateOf { chapterText.left(listState.firstVisibleItemIndex - titleItems) } }

    var selection by remember(chapter.url) { mutableStateOf<Pair<Int, TextRange>?>(null) }
    val selecting by rememberUpdatedState(selection != null)
    val lookUp = rememberLookUp()
    /** The saved highlights the selection touches. */
    fun touched(): List<Highlight> {
        val (block, range) = selection ?: return emptyList()
        return placed.filter { (_, at) -> at.first == block && at.second.first < range.max && at.second.last + 1 > range.min }
            .map { it.first }
    }

    // Read through State, so the long-lived scroll and key handlers see the latest values.
    val nextUrl by rememberUpdatedState(chapter.nextUrl.takeIf { settings.autoContinue && !loading })
    val openNext by rememberUpdatedState<() -> Unit> { nextUrl?.let(onOpen) }

    /** Moves one screen less one line, so no line is skipped; forward at the end opens the next chapter. */
    fun turnPage(forward: Boolean) {
        if (forward && !listState.canScrollForward) {
            openNext()
            return
        }
        // Not back when turning back, as the shorter page would leave lines out.
        if (forward) barAway = true
        val line = with(density) { (settings.fontSizeSp * settings.lineSpacing).sp.toPx() }
        val step = listState.layoutInfo.viewportSize.height - line
        scope.launch { listState.animateScrollBy(if (forward) step else -step) }
    }

    // Pulling on past the end of the chapter, by about a third of a screen, opens the next one.
    val pullPastEnd = remember(listState) {
        object : NestedScrollConnection {
            var pulled = 0f

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y < 0 && consumed.y == 0f) {
                    pulled -= available.y
                    if (pulled > listState.layoutInfo.viewportSize.height / 3f) {
                        pulled = 0f
                        openNext()
                    }
                } else {
                    pulled = 0f
                }
                return Offset.Zero
            }
        }
    }

    // Read aloud: the paragraph being read is shaded and kept on screen.
    val context = LocalContext.current
    val readingThis = ReadAloud.chapter?.url == chapter.url
    val speaking = readingThis && ReadAloud.playing
    LaunchedEffect(listState, speaking) {
        if (!speaking) return@LaunchedEffect
        snapshotFlow { ReadAloud.paragraph }.collectLatest { paragraph ->
            val item = titleItems + paragraph
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == item }) listState.animateScrollToItem(item)
        }
    }

    // Keep the screen on while this chapter shows, if asked; leaving the Reader lets it sleep again.
    val view = LocalView.current
    DisposableEffect(view, settings.keepScreenOn) {
        view.keepScreenOn = settings.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(shown) { if (shown) focus.requestFocus() }

    /** Closes the find bar and gives focus back to the page, for the volume keys. */
    fun closeFind() {
        finding = false
        findQuery = ""
        focus.requestFocus()
    }
    BackHandler(enabled = finding, onBack = ::closeFind)
    BackHandler(enabled = selection != null) { selection = null }

    Surface(
        color = theme.paper,
        contentColor = theme.ink,
        modifier = modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                val forward = when (event.key) {
                    Key.VolumeDown -> true
                    Key.VolumeUp -> false
                    else -> return@onPreviewKeyEvent false
                }
                if (!settings.pageTurning || !shown) return@onPreviewKeyEvent false
                // Take the key up too, so the volume does not change.
                if (event.type == KeyEventType.KeyDown) turnPage(forward)
                true
            }
            .focusRequester(focus)
            .focusable(),
    ) {
        Column {
            RetractingBar(
                away = barAway,
                onAway = { barAway = it },
                modifier = Modifier.weight(1f),
                held = finding,
                // The text stays where it is under the finger that selects it.
                over = selection != null,
                bar = {
                    Column(Modifier.background(theme.paper)) {
                        val selected = selection
                        if (selected != null && onHighlight != null) {
                            HighlightBar(
                                canRemove = touched().isNotEmpty(),
                                onColor = { color ->
                                    val (block, range) = selected
                                    onRemoveHighlights(touched())
                                    onHighlight(
                                        Highlight(
                                            chapterUrl = normalizeUrl(chapter.url),
                                            block = block,
                                            start = range.min,
                                            end = range.max,
                                            text = texts[block].substring(range.min, range.max),
                                            color = color,
                                            createdAt = System.currentTimeMillis(),
                                        ),
                                    )
                                    selection = null
                                },
                                onRemove = {
                                    onRemoveHighlights(touched())
                                    selection = null
                                },
                                onLookUp = { kind ->
                                    val (block, range) = selected
                                    lookUp(kind, texts[block].substring(range.min, range.max))
                                    selection = null
                                },
                                onClose = { selection = null },
                            )
                        } else if (finding) {
                            FindBar(
                                query = findQuery,
                                onQueryChange = {
                                    findQuery = it
                                    findIndex = 0
                                },
                                current = if (currentMatch == null) 0 else findIndex + 1,
                                total = matches.size,
                                onPrevious = { findIndex = (findIndex - 1 + matches.size) % matches.size },
                                onNext = { findIndex = (findIndex + 1) % matches.size },
                                onClose = ::closeFind,
                            )
                        } else {
                            Row(Modifier.fillMaxWidth().padding(4.dp)) {
                                IconButton(onClick = onBack) {
                                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back to the web page")
                                }
                                Spacer(Modifier.weight(1f))
                                downloadButton()
                                IconButton(onClick = { finding = true }) {
                                    Icon(painterResource(R.drawable.ic_search), contentDescription = "Find in chapter")
                                }
                                IconButton(onClick = {
                                    when {
                                        speaking -> ReadAloud.pause(context)
                                        readingThis -> ReadAloud.resume(context)
                                        else -> ReadAloud.play(context, chapter, listState.firstVisibleItemIndex - titleItems, aloud)
                                    }
                                }) {
                                    Icon(
                                        painterResource(if (speaking) R.drawable.ic_pause else R.drawable.ic_play_arrow),
                                        contentDescription = if (speaking) "Pause reading aloud" else "Read aloud",
                                    )
                                }
                                IconButton(onClick = { showTextSettings = true }) {
                                    Text("Aa", fontSize = 18.sp)
                                }
                                OptionsMenu(
                                    listOfNotNull(
                                        onPickText?.let { MenuOption("Show Reader the chapter text", onClick = it) },
                                        onForgetPick?.let { MenuOption("Forget the text picked for this site", onClick = it) },
                                        MenuOption(if (settings.fullScreen) "Exit full screen" else "Full screen") { settings.fullScreen = !settings.fullScreen },
                                        onReport?.let { MenuOption("Report text that looks wrong", onClick = it) },
                                        MenuOption("Settings", onClick = onSettings),
                                    ),
                                )
                            }
                        }
                        if (readingThis) AloudBar(settings)
                        HorizontalDivider(color = theme.muted)
                    }
                },
            ) {
                Column {
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = theme.accent, trackColor = theme.muted)
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = MARGIN * settings.margins, vertical = 16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .nestedScroll(pullPastEnd)
                            .pointerInput(settings.pageTurning, listState) {
                                if (!settings.pageTurning) return@pointerInput
                                // Watched before the paragraphs see it, as they take taps to select text.
                                // A long press or a drag is not a tap; a tap while text is selected only clears it.
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                    val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                        waitForUpOrCancellation(PointerEventPass.Initial)
                                    } ?: return@awaitEachGesture
                                    if ((up.position - down.position).getDistance() > viewConfiguration.touchSlop || selecting) {
                                        return@awaitEachGesture
                                    }
                                    when {
                                        up.position.x < size.width / 3f -> turnPage(forward = false)
                                        up.position.x > size.width * 2 / 3f -> turnPage(forward = true)
                                    }
                                }
                            },
                    ) {
                        chapter.novelTitle?.let { title ->
                            item {
                                Text(
                                    title,
                                    fontFamily = font,
                                    fontStyle = FontStyle.Italic,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                                )
                                HorizontalDivider(color = theme.muted, modifier = Modifier.padding(bottom = 16.dp))
                            }
                        }
                        chapter.chapterTitle?.let { title ->
                            item {
                                Text(
                                    title,
                                    fontFamily = font,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = (fontSize * 5 / 3).sp,
                                    lineHeight = 1.2.em,
                                    modifier = Modifier.padding(bottom = 16.dp),
                                )
                            }
                        }
                        itemsIndexed(chapter.blocks) { index, block ->
                            val shade = if (readingThis && index == ReadAloud.paragraph) Modifier.background(theme.muted) else Modifier
                            val text = highlightMatches(
                                block.text,
                                index,
                                matches,
                                findQuery.length,
                                currentMatch,
                                theme.accent.copy(alpha = 0.3f),
                                theme.accent.copy(alpha = 0.7f),
                                placed.filter { it.second.first == index }.map { (h, at) -> at.second to HIGHLIGHT_COLORS[h.color.coerceIn(HIGHLIGHT_COLORS.indices)] },
                                (block as? ReaderBlock.Paragraph)?.styles.orEmpty(),
                            )

                            /** The characters [part] of the block, for the reader to select. */
                            @Composable
                            fun Selectable(part: IntRange, modifier: Modifier, justify: Boolean) {
                                val first = part.first
                                val here = selection?.takeIf { (of, range) -> of == index && range.min >= first && range.max <= part.last + 1 }?.second
                                val selectedHere by rememberUpdatedState(here != null)
                                // A read-only text field, as it is the one text whose selection the app can see.
                                BasicTextField(
                                    value = TextFieldValue(text.subSequence(first, part.last + 1), here?.let { TextRange(it.start - first, it.end - first) } ?: TextRange.Zero),
                                    onValueChange = { value ->
                                        if (!value.selection.collapsed) selection = index to TextRange(value.selection.start + first, value.selection.end + first)
                                        else if (selectedHere) selection = null
                                    },
                                    readOnly = true,
                                    textStyle = TextStyle(
                                        color = theme.ink,
                                        fontFamily = font,
                                        fontSize = fontSize.sp,
                                        lineHeight = settings.lineSpacing.em,
                                        textAlign = if (justify) TextAlign.Justify else TextAlign.Start,
                                    ),
                                    modifier = modifier.onFocusChanged { if (!it.isFocused && selectedHere) selection = null },
                                )
                            }
                            when (block) {
                                is ReaderBlock.Paragraph -> Selectable(block.text.indices, shade.padding(bottom = 14.dp), settings.justify)
                                is ReaderBlock.Heading -> Text(
                                    text,
                                    fontFamily = font,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = (fontSize * 7 / 6).sp,
                                    modifier = shade.padding(vertical = 8.dp),
                                )
                                is ReaderBlock.Picture -> key(block) {
                                    ChapterPicture(block, loadPicture, theme, middleOnly = settings.pageTurning, onOpen = { picture = it })
                                }
                                is ReaderBlock.Break -> Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 22.dp), contentAlignment = Alignment.Center) {
                                    HorizontalDivider(Modifier.fillMaxWidth(0.3f), thickness = 2.dp, color = theme.muted)
                                }
                                is ReaderBlock.Table -> ChapterTable(block, theme, shade) { Selectable(it, Modifier, justify = false) }
                            }
                        }
                        if (settings.autoContinue && chapter.nextUrl != null) {
                            item {
                                Text(
                                    "Keep going for the next chapter",
                                    fontSize = 14.sp,
                                    fontStyle = FontStyle.Italic,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                                )
                            }
                        }
                    }
                }
            }
            Column(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
                LinearProgressIndicator(
                    progress = { progress },
                    color = theme.accent,
                    trackColor = theme.muted,
                    drawStopIndicator = {},
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(chapter.chapterTitle.orEmpty(), fontSize = 14.sp, maxLines = 1, modifier = Modifier.weight(1f))
                    Text(listOfNotNull(pace?.let { "About ${timeFor(left, it)} left" }, percentText(progress)).joinToString(" · "), fontSize = 14.sp, modifier = Modifier.padding(start = 12.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ChapterButton(chapter.prevUrl, loading, onOpen, theme.muted, theme.ink, Modifier.weight(1f)) {
                        Icon(painterResource(R.drawable.ic_chevron_left), contentDescription = null)
                        Text("Previous", fontSize = 16.sp, modifier = Modifier.padding(start = 4.dp))
                    }
                    ChapterButton(chapter.nextUrl, loading, onOpen, theme.accent, Color.White, Modifier.weight(1f)) {
                        Text("Next", fontSize = 16.sp, modifier = Modifier.padding(end = 4.dp))
                        Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null)
                    }
                }
            }
        }
        picture?.let { PictureScreen(it, onClose = { picture = null }) }
    }
    if (showTextSettings) {
        TextSettingsSheet(settings, onDismiss = { showTextSettings = false })
    }
}

/** Shown while text is selected: a colour to highlight it in, Google to look it up, or Remove for the highlights it touches. */
@Composable
private fun HighlightBar(canRemove: Boolean, onColor: (Int) -> Unit, onRemove: () -> Unit, onLookUp: (LookUp) -> Unit, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = "Cancel")
        }
        HIGHLIGHT_COLORS.forEachIndexed { i, color ->
            Box(
                Modifier
                    .padding(6.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 1f))
                    .clickable(onClickLabel = "Highlight in ${HIGHLIGHT_NAMES[i]}") { onColor(i) },
            )
        }
        Spacer(Modifier.weight(1f))
        if (canRemove) IconButton(onClick = onRemove) {
            Icon(painterResource(R.drawable.ic_delete), contentDescription = "Remove highlight")
        }
        IconButton(onClick = { onLookUp(LookUp.Define) }) {
            Icon(painterResource(R.drawable.ic_search), contentDescription = "Define with Google")
        }
        IconButton(onClick = { onLookUp(LookUp.Translate) }) {
            Icon(painterResource(R.drawable.ic_translate), contentDescription = "Translate with Google")
        }
    }
}

@Composable
private fun ChapterButton(
    url: String?,
    loading: Boolean,
    onOpen: (String) -> Unit,
    container: Color,
    content: Color,
    modifier: Modifier,
    label: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = { url?.let(onOpen) },
        enabled = url != null && !loading,
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
        modifier = modifier,
        content = label,
    )
}
