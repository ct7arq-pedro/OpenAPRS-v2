package com.openaprs.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val AccentCyan = Color(0xFF4DE8C2)
val BgDark = Color(0xFF121212)
val SurfaceDark = Color(0xFF1E1E1E)

private val OpenAprsColors = darkColorScheme(
    primary = AccentCyan,
    onPrimary = Color.Black,
    secondary = AccentCyan,
    background = BgDark,
    surface = SurfaceDark,
    onSurface = Color(0xFFE0E0E0),
    surfaceVariant = Color(0xFF2A2A2A)
)

@Composable
fun OpenAprsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = OpenAprsColors,
        content = content
    )
}
