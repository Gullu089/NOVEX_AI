package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val NovexDarkColorScheme = darkColorScheme(
    primary = NovexCyan,
    onPrimary = NovexBlack,
    secondary = NovexPurple,
    onSecondary = NovexText,
    tertiary = NovexCyanBright,
    background = NovexBlack,
    onBackground = NovexText,
    surface = NovexSurface,
    onSurface = NovexText,
    error = NovexCrimson
)

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = NovexDarkColorScheme,
        typography = Typography,
        content = content
    )
}
