package com.arvqa.novelreader.books

import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.settings.Settings
import kotlinx.coroutines.launch
import org.readium.r2.shared.publication.Publication

/**
 * The Books section: opens an EPUB from the phone and reads it where it is. The library
 * comes in a later step. [onBrowser] goes back to the browser, and [onLink] opens a link
 * from a book there.
 */
@Composable
fun BooksScreen(settings: Settings, onBrowser: () -> Unit, onLink: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var book by remember { mutableStateOf<Publication?>(null) }
    var opening by remember { mutableStateOf(false) }

    fun open(uri: Uri) {
        opening = true
        scope.launch {
            val started = SystemClock.elapsedRealtime()
            val result = openBook(context, uri)
            opening = false
            val message = when (result) {
                is OpenResult.Opened -> {
                    book = result.book
                    // For the engine trial: how long a book takes to open where it is.
                    "Opened in ${SystemClock.elapsedRealtime() - started} ms"
                }
                is OpenResult.Failed -> result.reason
            }
            SessionLog.log("Book: $message")
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(::open) }

    BackHandler(onBack = onBrowser)
    val current = book
    if (current != null) {
        DisposableEffect(current) {
            onDispose { current.close() }
        }
        BookReaderScreen(current, settings, onLink = onLink, onClose = { book = null }, modifier = modifier)
        return
    }
    Surface(modifier.fillMaxSize()) {
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Books", style = MaterialTheme.typography.headlineMedium)
            if (opening) {
                CircularProgressIndicator()
            } else {
                // Some file apps don't know the EPUB type and list the files as plain data.
                Button(onClick = { picker.launch(arrayOf("application/epub+zip", "application/octet-stream")) }) { Text("Open an EPUB file") }
            }
            TextButton(onClick = onBrowser) { Text("Back to the browser") }
        }
    }
}
