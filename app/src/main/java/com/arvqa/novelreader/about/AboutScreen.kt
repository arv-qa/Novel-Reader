package com.arvqa.novelreader.about

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.update.Release
import com.arvqa.novelreader.update.isNewer
import com.arvqa.novelreader.update.latestRelease
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.DateFormat
import java.util.Date

private const val CREATOR = "Anoop"
private const val SOURCE = "https://github.com/arv-qa/Novel-Reader"

/** The app's version, install date and creator, with a button to check GitHub for a newer release. */
@Composable
fun AboutScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val info = remember { context.packageManager.getPackageInfo(context.packageName, 0) }
    val version = info.versionName.orEmpty()
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var newer by remember { mutableStateOf<Release?>(null) }

    fun open(url: String) = context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    fun check() {
        checking = true
        newer = null
        scope.launch {
            val latest = withContext(Dispatchers.IO) {
                try {
                    latestRelease(null)?.first
                } catch (e: IOException) {
                    null
                }
            }
            checking = false
            when {
                latest == null -> result = "Couldn't reach GitHub. Check your connection and try again."
                isNewer(latest.tag, version) -> {
                    result = "NovelReader ${latest.tag} is available."
                    newer = latest
                }
                else -> result = "You have the latest version."
            }
        }
    }

    Surface(modifier.fillMaxSize()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back to the browser")
                }
                Text("About", style = MaterialTheme.typography.titleLarge)
            }
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.size(96.dp).clip(RoundedCornerShape(24.dp))
                        .background(colorResource(R.color.ic_launcher_background)),
                )
                Spacer(Modifier.height(12.dp))
                Text("NovelReader", style = MaterialTheme.typography.headlineSmall)
                Text("Ad-free reading for web novels", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(24.dp))
                Detail("Version", "$version (build ${info.longVersionCode})")
                Detail("Last updated", DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(info.lastUpdateTime)))
                Detail("Created by", CREATOR)
                Detail("Licence", "Apache 2.0")
                Spacer(Modifier.height(24.dp))
                FilledTonalButton(onClick = { check() }, enabled = !checking) {
                    Text(if (checking) "Checking…" else "Check for updates")
                }
                result?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)) }
                newer?.let { release ->
                    FilledTonalButton(onClick = { open(release.downloadUrl) }, modifier = Modifier.padding(top = 8.dp)) {
                        Text("Download ${release.tag}")
                    }
                }
                Spacer(Modifier.height(16.dp))
                TextButton(onClick = { open("$SOURCE/releases") }) { Text("Release notes") }
                TextButton(onClick = { open(SOURCE) }) { Text("Source code on GitHub") }
            }
        }
    }
}

@Composable
private fun Detail(label: String, value: String) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
        HorizontalDivider()
    }
}
