package com.arvqa.novelreader.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role

/** Picks where words typed in the address bar are searched; a tap saves and closes. */
@Composable
fun SearchEngineDialog(settings: Settings, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Search engine") },
        text = {
            Column {
                SearchEngine.entries.forEach { engine ->
                    Row(
                        Modifier.fillMaxWidth().selectable(
                            selected = engine == settings.searchEngine,
                            role = Role.RadioButton,
                            onClick = {
                                settings.searchEngine = engine
                                onDismiss()
                            },
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = engine == settings.searchEngine, onClick = null)
                        Text(engine.label)
                    }
                }
            }
        },
    )
}
