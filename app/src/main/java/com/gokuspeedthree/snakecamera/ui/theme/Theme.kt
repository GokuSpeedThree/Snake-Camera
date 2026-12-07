package com.gokuspeedthree.snakecamera.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val SnakeGreen = Color(0xFF7BE495)
private val SnakeGreenDark = Color(0xFF1F4D33)
private val SurfaceDark = Color(0xFF0B1F14)

private val SnakeColors = darkColorScheme(
    primary = SnakeGreen,
    onPrimary = Color(0xFF04220F),
    primaryContainer = SnakeGreenDark,
    onPrimaryContainer = Color(0xFFD6FFE2),
    secondary = Color(0xFF9FE0B4),
    onSecondary = Color(0xFF04220F),
    background = Color(0xFF07120C),
    onBackground = Color(0xFFE4F2E7),
    surface = SurfaceDark,
    onSurface = Color(0xFFE4F2E7),
    surfaceVariant = Color(0xFF17301F),
    onSurfaceVariant = Color(0xFFBFD6C6)
)

@Composable
fun SnakeCameraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SnakeColors,
        content = content
    )
}
