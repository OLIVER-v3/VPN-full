package com.zyro.vpn.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Neon = Color(0xFF3DA5FF)
val Navy = Color(0xFF0A1128)

private val Dark = darkColorScheme(
    primary = Neon, onPrimary = Color(0xFF001B3D), background = Navy, onBackground = Color(0xFFE6ECFF),
    surface = Color(0xFF111B3A), onSurface = Color(0xFFE6ECFF), surfaceVariant = Color(0xFF16224A),
    onSurfaceVariant = Color(0xFFA9B6DD), error = Color(0xFFFF5C7A),
)
private val Light = lightColorScheme(primary = Color(0xFF0B63E5))

@Composable
fun ZyroTheme(dark: Boolean, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
