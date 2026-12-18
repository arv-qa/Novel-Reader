package com.arvqa.novelreader.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.extract.ReaderBlock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

// Sepia reading colours from the mockup.
private val Paper = Color(0xFFF7EEDF)
private val Ink = Color(0xFF3B2F25)
private val Muted = Color(0xFFE9DCC6)
private val Accent = Color(0xFF5E7B57)

/**
 * A chapter as plain serif text, with Previous and Next at the bottom, like the mockup's
 * Reader Mode. Opens at [startParagraph] and reports the paragraph at the top as the
 * reader scrolls.
 */
@Composable
fun ReaderScreen(
    chapter: Chapter,
    loading: Boolean,
    startParagraph: Int,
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

    Surface(color = Paper, contentColor = Ink, modifier = modifier.fillMaxSize()) {
        Column {
            IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) {
                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back to the web page")
            }
            HorizontalDivider(color = Muted)
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent, trackColor = Muted)
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
                modifier = Modifier.weight(1f),
            ) {
                chapter.novelTitle?.let { title ->
                    item {
                        Text(
                            title,
                            fontFamily = FontFamily.Serif,
                            fontStyle = FontStyle.Italic,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                        )
                        HorizontalDivider(color = Muted, modifier = Modifier.padding(bottom = 16.dp))
                    }
                }
                chapter.chapterTitle?.let { title ->
                    item {
                        Text(
                            title,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            fontSize = 30.sp,
                            lineHeight = 1.2.em,
                            modifier = Modifier.padding(bottom = 16.dp),
                        )
                    }
                }
                items(chapter.blocks) { block ->
                    when (block) {
                        is ReaderBlock.Paragraph -> Text(
                            block.text,
                            fontFamily = FontFamily.Serif,
                            fontSize = 18.sp,
                            lineHeight = 1.6.em,
                            modifier = Modifier.padding(bottom = 14.dp),
                        )
                        is ReaderBlock.Heading -> Text(
                            block.text,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            fontSize = 21.sp,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                }
            }
            Column(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
                LinearProgressIndicator(
                    progress = { progress },
                    color = Accent,
                    trackColor = Muted,
                    drawStopIndicator = {},
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(chapter.chapterTitle.orEmpty(), fontSize = 14.sp, maxLines = 1, modifier = Modifier.weight(1f))
                    Text("${(progress * 100).toInt()}%", fontSize = 14.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ChapterButton(chapter.prevUrl, loading, onOpen, Muted, Ink, Modifier.weight(1f)) {
                        Icon(painterResource(R.drawable.ic_chevron_left), contentDescription = null)
                        Text("Previous", fontSize = 16.sp, modifier = Modifier.padding(start = 4.dp))
                    }
                    ChapterButton(chapter.nextUrl, loading, onOpen, Accent, Color.White, Modifier.weight(1f)) {
                        Text("Next", fontSize = 16.sp, modifier = Modifier.padding(end = 4.dp))
                        Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null)
                    }
                }
            }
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
