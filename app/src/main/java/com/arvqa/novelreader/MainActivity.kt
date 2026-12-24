package com.arvqa.novelreader

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import com.arvqa.novelreader.books.BooksScreen
import com.arvqa.novelreader.books.dropRestoredBookPages
import com.arvqa.novelreader.browser.BrowserScreen
import com.arvqa.novelreader.update.WhatsNewDialog

class MainActivity : FragmentActivity() {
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
        setContent {
            // Full screen hides the phone's bars; a swipe from the edge shows them for a moment.
            LaunchedEffect(app.settings.fullScreen) {
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (app.settings.fullScreen) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
            }
            MaterialTheme {
                // The camera cutout counts too, so the page stays clear of it when the status bar is hidden.
                Scaffold(modifier = Modifier.fillMaxSize(), contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)) { padding ->
                    var inBooks by rememberSaveable { mutableStateOf(false) }
                    var link by rememberSaveable { mutableStateOf<String?>(null) }
                    // The browser stays underneath Books, so its tabs are as they were on return.
                    BrowserScreen(
                        app.filterEngine, app.database, app.settings, app.downloads,
                        shown = !inBooks,
                        onBooks = { inBooks = true },
                        link = link,
                        onLinkOpened = { link = null },
                        modifier = Modifier.padding(padding),
                    )
                    if (inBooks) {
                        BooksScreen(
                            app.settings,
                            onBrowser = { inBooks = false },
                            onLink = {
                                link = it
                                inBooks = false
                            },
                            modifier = Modifier.padding(padding),
                        )
                    }
                }
                WhatsNewDialog()
            }
        }
    }
}
