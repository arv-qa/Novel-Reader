package com.arvqa.novelreader.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlin.math.cos
import kotlin.math.sin

/** A banner for today's season or festival, drawn in the app so it needs no downloads. */
@Composable
fun HomeBanner(modifier: Modifier = Modifier) {
    val banner = bannerFor(LocalDate.now())
    val (top, bottom) = colors(banner)
    val dark = banner == Banner.Christmas || banner == Banner.NewYear || banner == Banner.Diwali
    val ink = if (dark) Color.White else Color(0xFF1F2A1D)
    Box(
        modifier.clip(RoundedCornerShape(20.dp)).background(Brush.verticalGradient(listOf(top, bottom))),
        contentAlignment = Alignment.BottomStart,
    ) {
        Canvas(Modifier.fillMaxSize()) { decorate(banner) }
        Column(Modifier.padding(16.dp)) {
            Text(banner.title, style = MaterialTheme.typography.titleLarge, color = ink)
            Text(banner.line, style = MaterialTheme.typography.bodyMedium, color = ink.copy(alpha = 0.85f))
        }
    }
}

private fun colors(banner: Banner): Pair<Color, Color> = when (banner) {
    Banner.Winter -> Color(0xFFB9D3EE) to Color(0xFFEAF2FB)
    Banner.Spring -> Color(0xFFF8D7E2) to Color(0xFFE9F5DC)
    Banner.Summer -> Color(0xFFFFD978) to Color(0xFFFFF4D1)
    Banner.Autumn -> Color(0xFFF3C08F) to Color(0xFFFBEBDA)
    Banner.Christmas -> Color(0xFF9C2B2B) to Color(0xFFC94A3F)
    Banner.NewYear -> Color(0xFF1F2547) to Color(0xFF3B3F78)
    Banner.Diwali -> Color(0xFF3A1F4F) to Color(0xFF6B2D5C)
}

/** Fixed spots on the right side of the banner, as fractions of its width and height, with a size. */
private val SPOTS = listOf(
    Triple(0.66f, 0.22f, 0.8f), Triple(0.74f, 0.62f, 1.1f), Triple(0.82f, 0.18f, 1.0f),
    Triple(0.93f, 0.50f, 0.9f), Triple(0.70f, 0.86f, 0.7f), Triple(0.86f, 0.82f, 1.2f),
    Triple(0.96f, 0.14f, 0.7f), Triple(0.60f, 0.18f, 0.6f),
)

private fun DrawScope.decorate(banner: Banner) {
    val unit = size.height / 12
    when (banner) {
        Banner.Winter -> SPOTS.forEach { (x, y, s) -> snowflake(Offset(size.width * x, size.height * y), unit * s) }
        Banner.Spring -> SPOTS.forEachIndexed { i, (x, y, s) ->
            leaf(Offset(size.width * x, size.height * y), unit * s, i * 47f, if (i % 2 == 0) Color(0xFFF48FB1) else Color(0xFFF8BBD0))
        }
        Banner.Summer -> {
            val center = Offset(size.width * 0.82f, size.height * 0.4f)
            repeat(12) { i ->
                val a = Math.toRadians(i * 30.0)
                val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
                drawLine(Color(0xFFFFB300), center + dir * (unit * 3.2f), center + dir * (unit * 4.4f), strokeWidth = unit * 0.5f)
            }
            drawCircle(Color(0xFFFFB300), unit * 2.6f, center)
        }
        Banner.Autumn -> {
            val leafColors = listOf(Color(0xFFD84315), Color(0xFFEF6C00), Color(0xFF8D6E63))
            SPOTS.forEachIndexed { i, (x, y, s) -> leaf(Offset(size.width * x, size.height * y), unit * s * 1.3f, i * 61f, leafColors[i % 3]) }
        }
        Banner.Christmas -> {
            SPOTS.forEach { (x, y, s) -> drawCircle(Color.White.copy(alpha = 0.8f), unit * 0.25f * s, Offset(size.width * x, size.height * y)) }
            val base = Offset(size.width * 0.8f, size.height * 0.9f)
            val tree = Path().apply {
                moveTo(base.x, base.y - unit * 8)
                lineTo(base.x + unit * 3.5f, base.y - unit * 1)
                lineTo(base.x - unit * 3.5f, base.y - unit * 1)
                close()
            }
            drawRect(Color(0xFF6D4C41), Offset(base.x - unit * 0.5f, base.y - unit * 1.2f), Size(unit, unit * 1.2f))
            drawPath(tree, Color(0xFF2E7D32))
            drawCircle(Color(0xFFFFD54F), unit * 0.7f, Offset(base.x, base.y - unit * 8))
        }
        Banner.NewYear -> listOf(
            Triple(0.72f, 0.35f, Color(0xFFFFD54F)),
            Triple(0.88f, 0.30f, Color(0xFFF48FB1)),
            Triple(0.80f, 0.72f, Color(0xFF80DEEA)),
        ).forEach { (x, y, color) -> firework(Offset(size.width * x, size.height * y), unit * 2.4f, color) }
        Banner.Diwali -> {
            SPOTS.forEach { (x, y, s) -> drawCircle(Color(0xFFFFD54F).copy(alpha = 0.7f), unit * 0.2f * s, Offset(size.width * x, size.height * y * 0.6f)) }
            listOf(0.70f, 0.82f, 0.94f).forEach { x -> diya(Offset(size.width * x, size.height * 0.85f), unit) }
        }
    }
}

private fun DrawScope.snowflake(center: Offset, radius: Float) {
    repeat(3) { i ->
        val a = Math.toRadians(i * 60.0)
        val dir = Offset(cos(a).toFloat(), sin(a).toFloat()) * radius
        drawLine(Color.White, center - dir, center + dir, strokeWidth = radius / 4)
    }
}

private fun DrawScope.leaf(center: Offset, length: Float, degrees: Float, color: Color) {
    rotate(degrees, center) {
        drawOval(color, Offset(center.x - length, center.y - length / 2.5f), Size(length * 2, length / 1.25f))
    }
}

private fun DrawScope.firework(center: Offset, radius: Float, color: Color) {
    repeat(10) { i ->
        val a = Math.toRadians(i * 36.0)
        val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
        drawLine(color, center + dir * (radius * 0.35f), center + dir * radius, strokeWidth = radius / 10)
        drawCircle(color, radius / 10, center + dir * (radius * 1.2f))
    }
}

/** A clay lamp with its flame. */
private fun DrawScope.diya(base: Offset, unit: Float) {
    drawArc(Color(0xFFE65100), 0f, 180f, true, Offset(base.x - unit * 1.6f, base.y - unit * 1.6f), Size(unit * 3.2f, unit * 2.4f))
    drawOval(Color(0xFFFFC107), Offset(base.x - unit * 0.4f, base.y - unit * 1.9f), Size(unit * 0.8f, unit * 1.4f))
}
