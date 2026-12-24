package com.arvqa.novelreader.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arvqa.novelreader.settings.FONT_SIZES
import com.arvqa.novelreader.settings.LINE_SPACINGS
import com.arvqa.novelreader.settings.ReaderFont
import com.arvqa.novelreader.settings.ReaderTheme
import com.arvqa.novelreader.settings.Settings

/** The Aa sheet: text size, line spacing, font, theme, page turning and auto-continue. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextSettingsSheet(settings: Settings, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Text", style = MaterialTheme.typography.titleLarge)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedButton(
                    onClick = { settings.fontSizeSp -= FONT_SIZES.step },
                    enabled = settings.fontSizeSp > FONT_SIZES.first,
                ) { Text("A", fontSize = 14.sp) }
                Text("${settings.fontSizeSp}", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(
                    onClick = { settings.fontSizeSp += FONT_SIZES.step },
                    enabled = settings.fontSizeSp < FONT_SIZES.last,
                ) { Text("A", fontSize = 22.sp) }
            }
            Choices("Line spacing", LINE_SPACINGS, settings.lineSpacing, { settings.lineSpacing = it }) {
                when (it) {
                    LINE_SPACINGS.first() -> "Compact"
                    LINE_SPACINGS.last() -> "Relaxed"
                    else -> "Normal"
                }
            }
            Choices("Font", ReaderFont.entries, settings.font, { settings.font = it }) { it.label }
            Text("Theme", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReaderTheme.entries.forEach { theme ->
                    FilterChip(
                        selected = theme == settings.theme,
                        onClick = { settings.theme = theme },
                        label = { Text(theme.label) },
                        leadingIcon = {
                            Box(Modifier.size(16.dp).clip(CircleShape).background(theme.paper))
                        },
                    )
                }
            }
            Toggle("Tap the sides or press a volume key to turn the page", settings.pageTurning) { settings.pageTurning = it }
            Toggle("Go on to the next chapter at the end", settings.autoContinue) { settings.autoContinue = it }
            Toggle("Keep the screen on while reading", settings.keepScreenOn) { settings.keepScreenOn = it }
        }
    }
}

@Composable
internal fun <T> Choices(title: String, options: List<T>, selected: T, onSelect: (T) -> Unit, label: (T) -> String) {
    Text(title, style = MaterialTheme.typography.titleSmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(label(option)) })
        }
    }
}

@Composable
internal fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
