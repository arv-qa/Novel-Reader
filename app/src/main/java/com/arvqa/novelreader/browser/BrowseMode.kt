package com.arvqa.novelreader.browser

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R

/** How the browser shows a page. */
enum class BrowseMode(val label: String, val description: String, @DrawableRes val icon: Int) {
    Clean("Clean Web", "A clean, distraction-free page.", R.drawable.ic_clean_web),
    Reader("Reader Mode", "An immersive reading experience.", R.drawable.ic_reader_mode),
    Normal("Normal Web", "The original website (with ads, menus, etc.).", R.drawable.ic_normal_web),
}

/** The chip under the address bar that shows the current mode and opens the Browse Mode sheet. */
@Composable
fun BrowseModeChip(mode: BrowseMode, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AssistChip(
        onClick = onClick,
        label = { Text(mode.label) },
        leadingIcon = { Icon(painterResource(mode.icon), contentDescription = null, Modifier.size(18.dp)) },
        trailingIcon = { Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = "Change browse mode") },
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseModeSheet(current: BrowseMode, onSelect: (BrowseMode) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "Browse Mode",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 24.dp, bottom = 8.dp),
        )
        BrowseMode.entries.forEach { mode ->
            val selected = mode == current
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
                    .clickable { onSelect(mode) }
                    .padding(12.dp),
            ) {
                Icon(painterResource(mode.icon), contentDescription = null)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(mode.label, style = MaterialTheme.typography.titleMedium)
                    Text(mode.description, style = MaterialTheme.typography.bodySmall)
                }
                if (selected) Icon(painterResource(R.drawable.ic_check), contentDescription = "Selected")
            }
        }
        Spacer(Modifier.padding(bottom = 24.dp))
    }
}
