package com.arvqa.novelreader

import android.Manifest
import android.content.ContentResolver
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import com.arvqa.novelreader.backup.RestoreBackup
import com.arvqa.novelreader.books.BooksScreen
import com.arvqa.novelreader.books.dropRestoredBookPages
import com.arvqa.novelreader.browser.BrowserScreen
import com.arvqa.novelreader.home.WelcomeScreen
import com.arvqa.novelreader.update.WhatsNewDialog

class MainActivity : FragmentActivity() {
    /** The welcome screen is up, asking for the browser or Books. */
    private var welcome by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        dropRestoredBookPages(supportFragmentManager) { super.onCreate(savedInstanceState) }
        enableEdgeToEdge()
        val app = application as NovelReaderApp
        // Update notifications need this on Android 13+. Android stops asking after two refusals.
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
                .launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // Here, not when the app's process starts, because only an app on screen may start a download.
        app.downloads.resumeOnOpen()
        // Not when Android brings a closed app back as it was, or when it opens for a book.
        if (savedInstanceState == null) welcome = !openBookFrom(intent)
        setContent {
            // Full screen hides the phone's bars; a swipe from the edge shows them for a moment.
            LaunchedEffect(app.settings.fullScreen) {
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (app.settings.fullScreen) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
            }
            MaterialTheme {
                // The camera cutout counts too, so the page stays clear of it when the status bar is hidden.
                Scaffold(modifier = Modifier.fillMaxSize().then(if (welcome) BEHIND_WELCOME else Modifier), contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)) { padding ->
                    var link by rememberSaveable { mutableStateOf<String?>(null) }
                    // The browser stays underneath Books, so its tabs are as they were on return.
                    BrowserScreen(
                        app.filterEngine, app.database, app.settings, app.downloads,
                        shown = !app.settings.inBooks,
                        onBooks = { app.settings.inBooks = true },
                        link = link,
                        onLinkOpened = { link = null },
                        onAddBook = {
                            app.settings.inBooks = true
                            // The address behind a Download button often works only for a while.
                            app.books.addLink(it, keep = true)
                        },
                        modifier = Modifier.padding(padding),
                    )
                    if (app.settings.inBooks) {
                        BooksScreen(
                            app.books,
                            app.settings,
                            onBrowser = { app.settings.inBooks = false },
                            onLink = {
                                link = it
                                app.settings.inBooks = false
                            },
                            modifier = Modifier.padding(padding),
                        )
                    }
                }
                if (welcome) {
                    val open = { books: Boolean ->
                        app.settings.inBooks = books
                        welcome = false
                    }
                    WelcomeScreen(
                        blurred = CAN_BLUR,
                        onBrowser = { open(false) },
                        onBooks = { open(true) },
                        onLeave = { moveTaskToBack(true) },
                    )
                } else {
                    WhatsNewDialog()
                }
                RestoreBackup(app.autoBackup)
            }
        }
    }

    /** Leaving the app saves a backup, so a recent one is there when it is needed. */
    override fun onStop() {
        super.onStop()
        (application as NovelReaderApp).autoBackup.save()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (openBookFrom(intent)) welcome = false
    }

    /** Adds and opens the EPUB that another app opened or shared with this one, if [intent] is about one, and says whether it was. */
    private fun openBookFrom(intent: Intent): Boolean {
        // Reopening the app from the recent apps repeats the intent that first started it.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return false
        val file = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        if (file?.scheme != ContentResolver.SCHEME_CONTENT) return false
        val app = application as NovelReaderApp
        app.settings.inBooks = true
        app.books.add(listOf(file), open = true)
        return true
    }
}

/** Compose blurs only on Android 12 and later; before that the welcome screen fades the app more. */
private val CAN_BLUR = Build.VERSION.SDK_INT >= 31

/** The app behind the welcome screen: blurred, and skipped by screen readers. */
private val BEHIND_WELCOME = Modifier.blur(9.dp).clearAndSetSemantics {}
