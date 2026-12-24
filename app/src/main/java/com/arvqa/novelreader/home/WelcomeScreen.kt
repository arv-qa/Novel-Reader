package com.arvqa.novelreader.home

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R

/**
 * Asks whether to open the browser or Books, over the faded app. [blurred] says the app
 * underneath is blurred too, so it needs less fading. [onLeave] is the phone's Back.
 */
@Composable
fun WelcomeScreen(blurred: Boolean, onBrowser: () -> Unit, onBooks: () -> Unit, onLeave: () -> Unit) {
    BackHandler(onBack = onLeave)
    // A Surface takes the touches, so none reach the app underneath.
    Surface(
        Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface.copy(alpha = if (blurred) 0.55f else 0.94f),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(24.dp).widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(72.dp).clip(CircleShape).background(colorResource(R.color.ic_launcher_background)),
                    contentAlignment = Alignment.Center,
                ) {
                    // The launcher icon's picture has an 18 dp margin on each side, cut off here.
                    Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, Modifier.requiredSize(108.dp))
                }
                Text(
                    "Welcome to NovelReader",
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                )
                Text("What would you like to open?", style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                Row(
                    Modifier.padding(top = 28.dp).fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    val half = Modifier.weight(1f).fillMaxHeight()
                    SectionButton(R.drawable.ic_normal_web, "Browser", "Web novels online", onBrowser, half)
                    SectionButton(R.drawable.ic_book, "Books", "EPUBs you've added", onBooks, half)
                }
            }
        }
    }
}

@Composable
private fun SectionButton(@DrawableRes icon: Int, name: String, line: String, onClick: () -> Unit, modifier: Modifier) {
    Button(onClick, modifier.heightIn(min = 176.dp), shape = RoundedCornerShape(28.dp), contentPadding = PaddingValues(12.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(icon), contentDescription = null, Modifier.size(44.dp))
            Text(name, style = MaterialTheme.typography.titleLarge)
            Text(line, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        }
    }
}
