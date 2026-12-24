package com.arvqa.novelreader.books

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.reader.Choices
import com.arvqa.novelreader.reader.Toggle
import com.arvqa.novelreader.settings.PageTurn
import com.arvqa.novelreader.settings.Settings
import kotlin.math.roundToInt

/** The Aa sheet of a book: its text, colours, brightness and page turning. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookStyleSheet(settings: Settings, onDismiss: () -> Unit) {
    val style = settings.bookStyle
    fun change(to: BookStyle) {
        settings.bookStyle = to
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Level("Text size", "${percent(style.textSize)}%", style.textSize, BOOK_TEXT_SIZES, step = 0.1f) { change(style.copy(textSize = it)) }
            Level("Margins", "${percent(style.margins)}%", style.margins, BOOK_MARGINS, step = 0.25f) { change(style.copy(margins = it)) }
            Choices("Theme", BookTheme.entries, style.theme, { change(style.copy(theme = it)) }) { it.name }
            Choices("Font", BookFont.entries, style.font, { change(style.copy(font = it)) }) { it.label }
            Toggle("Keep the book's own styling", style.ownStyle) { change(style.copy(ownStyle = it)) }
            if (!style.ownStyle) {
                Level("Line spacing", "${percent(style.lineSpacing)}%", style.lineSpacing, BOOK_LINE_SPACINGS, step = 0.1f) { change(style.copy(lineSpacing = it)) }
                Choices("Alignment", BookAlign.entries, style.align, { change(style.copy(align = it)) }) { it.label }
            }
            Toggle("Use the phone's brightness", style.brightness == null) { change(style.copy(brightness = if (it) null else 0.5f)) }
            style.brightness?.let { Level("Brightness", "${percent(it)}%", it, 0f..1f) { level -> change(style.copy(brightness = level)) } }
            Toggle("Scroll instead of turning pages", style.scroll) { change(style.copy(scroll = it)) }
            if (!style.scroll) Choices("Page turn", PageTurn.entries, settings.pageTurn, { settings.pageTurn = it }) { it.name }
            Toggle("Tap the sides or press a volume key to turn the page", settings.pageTurning) { settings.pageTurning = it }
            Toggle("Keep the screen on while reading", settings.keepScreenOn) { settings.keepScreenOn = it }
        }
    }
}

private fun percent(level: Float) = (level * 100).roundToInt()

/** A slider named [title], moving in steps of [step], or freely when that is 0. */
@Composable
private fun Level(title: String, shown: String, value: Float, range: ClosedFloatingPointRange<Float>, step: Float = 0f, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.weight(1f))
        Text(shown, style = MaterialTheme.typography.bodySmall)
    }
    val steps = if (step == 0f) 0 else ((range.endInclusive - range.start) / step).roundToInt() - 1
    // The slider also reports a value that didn't change, which would lay the page out again.
    Slider(value = value, onValueChange = { if (it != value) onChange(it) }, valueRange = range, steps = steps)
}
