package com.arvqa.novelreader.browser

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R

/** How the browser shows a page. [shortLabel] fits on the mode buttons. */
enum class BrowseMode(val label: String, val shortLabel: String, @DrawableRes val icon: Int) {
    Clean("Clean Web", "Clean", R.drawable.ic_clean_web),
    Reader("Reader Mode", "Reader", R.drawable.ic_reader_mode),
    Normal("Normal Web", "Normal", R.drawable.ic_normal_web),
}

/** The row of mode buttons under the address bar, with the current mode selected. */
@Composable
fun BrowseModeButtons(current: BrowseMode, onSelect: (BrowseMode) -> Unit, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(modifier) {
        BrowseMode.entries.forEachIndexed { index, mode ->
            SegmentedButton(
                selected = mode == current,
                onClick = { onSelect(mode) },
                shape = SegmentedButtonDefaults.itemShape(index, BrowseMode.entries.size),
                icon = { Icon(painterResource(mode.icon), contentDescription = null, Modifier.size(18.dp)) },
                label = { Text(mode.shortLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}
