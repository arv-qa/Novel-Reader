package com.arvqa.novelreader.reader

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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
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
import com.arvqa.novelreader.browser.FindBar
import com.arvqa.novelreader.data.Highlight
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.extract.ReaderBlock
import com.arvqa.novelreader.settings.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * A chapter as plain text, with Previous and Next at the bottom, like the mockup's
 * Reader Mode, in the font, size and colours from [settings]. Opens at [startParagraph]
 * and reports the paragraph at the top as the reader scrolls. Read aloud saves its
 * progress only with [saveProgress], which is off in incognito tabs. Text selected in a
 * paragraph can be highlighted: [highlights] are this chapter's, and [onHighlight] and
 * [onRemoveHighlights] save and delete them. When Reader Mode closes, [onClose] gets the
 * text of the paragraph at the top, so the web page can scroll to it. [onReport] reports
 * text that came out wrong, [onSaveOffline] saves the chapter to read offline or, when
 * it is [saved], removes it, [onPickText] lets the reader show where the chapter text is
 * on the page, and [onForgetPick] forgets that place for the site; each is null when it
 * can't be used.
 */
@Composable
fun ReaderScreen(
    chapter: Chapter,
    loading: Boolean,
    settings: Settings,
    startParagraph: Int,
    saveProgress: Boolean,
    onProgress: (paragraph: Int, percent: Float) -> Unit,
    onBack: () -> Unit,
    onClose: (chapterUrl: String, paragraphText: String) -> Unit,
    onReport: () -> Unit,
    saved: Boolean,
    onSaveOffline: ((saved: Boolean) -> Unit)?,
    onPickText: (() -> Unit)?,
    onForgetPick: (() -> Unit)?,
    onOpen: (url: String) -> Unit,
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
            val (shown, state) = current
            val block = (state.firstVisibleItemIndex - listOfNotNull(shown.novelTitle, shown.chapterTitle).size).coerceAtLeast(0)
            shown.blocks.getOrNull(block)?.let { close(shown.url, textOf(it)) }
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex }.collectLatest { first ->
            delay(500) // save once scrolling settles
            onProgress((first - titleItems).coerceAtLeast(0), progress)
        }
    }

    val theme = settings.theme
    val font = settings.font.family
    val fontSize = settings.fontSizeSp
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var showTextSettings by remember { mutableStateOf(false) }

    // Find in chapter: every match is shaded, and the current one is scrolled into view.
    var finding by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var findIndex by remember { mutableIntStateOf(0) }
    val matches = remember(chapter, findQuery) { findMatches(chapter.blocks.map(::textOf), findQuery) }
    val currentMatch = matches.getOrNull(findIndex)
    LaunchedEffect(chapter.url) { findIndex = 0 }
    LaunchedEffect(currentMatch) {
        val item = titleItems + (currentMatch ?: return@LaunchedEffect).block
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == item }) listState.animateScrollToItem(item)
    }

    // Highlights: where each saved one is now, and the text selected in one paragraph.
    val texts = remember(chapter) { chapter.blocks.map(::textOf) }
    val placed = remember(texts, highlights) {
        highlights.mapNotNull { h -> locateHighlight(h.block, h.start, h.end, h.text, texts)?.let { h to it } }
    }
    var selection by remember(chapter.url) { mutableStateOf<Pair<Int, TextRange>?>(null) }
    val selecting by rememberUpdatedState(selection != null)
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
    LaunchedEffect(Unit) { focus.requestFocus() }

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
                if (!settings.pageTurning) return@onPreviewKeyEvent false
                // Take the key up too, so the volume does not change.
                if (event.type == KeyEventType.KeyDown) turnPage(forward)
                true
            }
            .focusRequester(focus)
            .focusable(),
    ) {
        Column {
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
                    onSaveOffline?.let { save ->
                        IconButton(onClick = { save(saved) }) {
                            Icon(
                                painterResource(if (saved) R.drawable.ic_offline_pin else R.drawable.ic_download),
                                contentDescription = if (saved) "Remove the offline copy" else "Save to read offline",
                            )
                        }
                    }
                    IconButton(onClick = { finding = true }) {
                        Icon(painterResource(R.drawable.ic_search), contentDescription = "Find in chapter")
                    }
                    IconButton(onClick = {
                        when {
                            speaking -> ReadAloud.pause(context)
                            readingThis -> ReadAloud.play(context, chapter, ReadAloud.paragraph, saveProgress)
                            else -> ReadAloud.play(context, chapter, listState.firstVisibleItemIndex - titleItems, saveProgress)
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
                    Box {
                        var showMenu by remember { mutableStateOf(false) }
                        IconButton(onClick = { showMenu = true }) {
                            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "More options")
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            onPickText?.let { pick ->
                                DropdownMenuItem(
                                    text = { Text("Show Reader the chapter text") },
                                    onClick = {
                                        showMenu = false
                                        pick()
                                    },
                                )
                            }
                            onForgetPick?.let { forget ->
                                DropdownMenuItem(
                                    text = { Text("Forget the text picked for this site") },
                                    onClick = {
                                        showMenu = false
                                        forget()
                                    },
                                )
                            }
DropdownMenuItem(
                                text = { Text(if (settings.fullScreen) "Exit full screen" else "Full screen") },
                                onClick = {
                                    showMenu = false
                                    settings.fullScreen = !settings.fullScreen
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Report text that looks wrong") },
                                onClick = {
                                    showMenu = false
                                    onReport()
                                },
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = theme.muted)
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = theme.accent, trackColor = theme.muted)
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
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
                        textOf(block),
                        index,
                        matches,
                        findQuery.length,
                        currentMatch,
                        theme.accent.copy(alpha = 0.3f),
                        theme.accent.copy(alpha = 0.7f),
                        placed.filter { it.second.first == index }.map { (h, at) -> at.second to HIGHLIGHT_COLORS[h.color.coerceIn(HIGHLIGHT_COLORS.indices)] },
                    )
                    when (block) {
                        // A read-only text field, as it is the one text whose selection the app can see.
                        is ReaderBlock.Paragraph -> BasicTextField(
                            value = TextFieldValue(text, selection?.takeIf { it.first == index }?.second ?: TextRange.Zero),
                            onValueChange = { value ->
                                selection = if (value.selection.collapsed) {
                                    selection?.takeIf { it.first != index }
                                } else {
                                    index to value.selection
                                }
                            },
                            readOnly = true,
                            textStyle = TextStyle(
                                color = theme.ink,
                                fontFamily = font,
                                fontSize = fontSize.sp,
                                lineHeight = settings.lineSpacing.em,
                            ),
                            modifier = shade
                                .padding(bottom = 14.dp)
                                .onFocusChanged { if (!it.isFocused && selection?.first == index) selection = null },
                        )
                        is ReaderBlock.Heading -> Text(
                            text,
                            fontFamily = font,
                            fontWeight = FontWeight.Bold,
                            fontSize = (fontSize * 7 / 6).sp,
                            modifier = shade.padding(vertical = 8.dp),
                        )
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
                    Text("${(progress * 100).toInt()}%", fontSize = 14.sp)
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
    }
    if (showTextSettings) {
        TextSettingsSheet(settings, onDismiss = { showTextSettings = false })
    }
}

/** Shown while text is selected: a colour to highlight it in, or Remove for the highlights it touches. */
@Composable
private fun HighlightBar(canRemove: Boolean, onColor: (Int) -> Unit, onRemove: () -> Unit, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = "Cancel")
        }
        Text("Highlight", fontSize = 16.sp, modifier = Modifier.padding(end = 8.dp))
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
        if (canRemove) TextButton(onClick = onRemove) { Text("Remove") }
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
