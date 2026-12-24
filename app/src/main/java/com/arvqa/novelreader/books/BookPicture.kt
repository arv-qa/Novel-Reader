package com.arvqa.novelreader.books

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import com.arvqa.novelreader.R
import org.readium.r2.shared.util.resource.Resource

private const val MAX_PICTURE_BYTES = 30L * 1024 * 1024

/** The picture in [file], made smaller while it stays at least [width] wide, or null when it can't be drawn. */
internal suspend fun picture(file: Resource, width: Int): Bitmap? {
    val size = file.length().getOrNull() ?: return null
    if (size > MAX_PICTURE_BYTES) return null
    val bytes = file.read().getOrNull() ?: return null
    // Measured first, as a small file can hold a picture too big for memory.
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    if (options.outWidth <= 0 || options.outHeight <= 0) return null
    options.inJustDecodeBounds = false
    options.inSampleSize = Integer.highestOneBit(maxOf(options.outWidth / width, options.outHeight / (width * 2), 1))
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

/** A [picture] from a book on the whole screen, made larger with two fingers. */
@Composable
fun PictureScreen(picture: Bitmap, onClose: () -> Unit, modifier: Modifier = Modifier) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    BackHandler(onBack = onClose)
    Box(
        modifier.fillMaxSize().background(Color.Black).clipToBounds().pointerInput(Unit) {
            detectTransformGestures { _, pan, zoom, _ ->
                scale = (scale * zoom).coerceIn(1f, 5f)
                val farX = size.width * (scale - 1) / 2
                val farY = size.height * (scale - 1) / 2
                offset = Offset((offset.x + pan.x).coerceIn(-farX, farX), (offset.y + pan.y).coerceIn(-farY, farY))
            }
        },
    ) {
        Image(
            picture.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        )
        IconButton(onClick = onClose) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = "Close the picture", tint = Color.White)
        }
    }
}
