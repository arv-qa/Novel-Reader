package com.arvqa.novelreader.update

import android.content.Context
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** After an update, shows this version's release notes once. */
@Composable
fun WhatsNewDialog() {
    val context = LocalContext.current
    var shown by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(Unit) { shown = withContext(Dispatchers.IO) { notesAfterUpdate(context) } }
    val (version, notes) = shown ?: return
    AlertDialog(
        onDismissRequest = { shown = null },
        confirmButton = { TextButton(onClick = { shown = null }) { Text("Close") } },
        title = { Text("What's new in $version") },
        text = { Text(notes, Modifier.verticalScroll(rememberScrollState())) },
    )
}

/** This version and its notes, the first time the app opens after an update; otherwise null. */
private fun notesAfterUpdate(context: Context): Pair<String, String>? {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    val version = info.versionName.orEmpty()
    val prefs = updatePrefs(context)
    if (info.firstInstallTime == info.lastUpdateTime || prefs.getString("notesShown", null) == version) return null
    val release = try {
        releaseForTag("v$version")
    } catch (e: IOException) {
        return null // Offline: try again next launch.
    }
    prefs.edit().putString("notesShown", version).apply()
    return release?.let { version to plainNotes(it.notes) }
}
