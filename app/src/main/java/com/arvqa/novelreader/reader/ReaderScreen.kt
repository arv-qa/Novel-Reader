package com.arvqa.novelreader.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.browser.FindBar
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
 * progress only with [saveProgress], which is off in incognito tabs.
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
    onOpen: (url: String) -> Unit,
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

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    /** Closes the find bar and gives focus back to the page, for the volume keys. */
    fun closeFind() {
        finding = false
        findQuery = ""
        focus.requestFocus()
    }
    BackHandler(enabled = finding, onBack = ::closeFind)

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
            if (finding) {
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
                        detectTapGestures { tap ->
                            when {
                                tap.x < size.width / 3f -> turnPage(forward = false)
                                tap.x > size.width * 2 / 3f -> turnPage(forward = true)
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
                    )
                    when (block) {
                        is ReaderBlock.Paragraph -> Text(
                            text,
                            fontFamily = font,
                            fontSize = fontSize.sp,
                            lineHeight = settings.lineSpacing.em,
                            modifier = shade.padding(bottom = 14.dp),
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
