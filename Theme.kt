package com.jarvis.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

object J {
    val Black = Color(0xFF02050C)
    val Navy = Color(0xFF081330)
    val Panel = Color(0xFF0E1D3F)
    val Blue = Color(0xFF2F7BFF)
    val Cyan = Color(0xFF00E5FF)
    val Text = Color(0xFFE8F3FF)
    val Muted = Color(0xFF8AA0C8)
    val Danger = Color(0xFFFF5C7A)
}

@Composable
fun JarvisTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = J.Cyan, onPrimary = J.Black, secondary = J.Blue,
            background = J.Black, onBackground = J.Text,
            surface = J.Navy, onSurface = J.Text,
            surfaceVariant = J.Panel, onSurfaceVariant = J.Muted,
            error = J.Danger, outline = J.Blue
        ),
        content = content
    )
}

@Composable
fun HudBackground(content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(J.Black, J.Navy, J.Black)))
            .drawBehind {
                val c = Offset(size.width / 2, size.height * 0.30f)
                drawCircle(
                    Brush.radialGradient(listOf(J.Blue.copy(alpha = 0.18f), Color.Transparent), center = c, radius = size.width * 0.9f),
                    radius = size.width * 0.9f, center = c
                )
            },
        content = content
    )
}
