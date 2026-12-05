package dev.balearic.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Teal = Color(0xFF0E7490)

private val Light = lightColorScheme(
    primary = Teal, onPrimary = Color.White,
    primaryContainer = Color(0xFFCFF1F7), onPrimaryContainer = Color(0xFF00363F),
    secondary = Color(0xFF4A6268), background = Color(0xFFF7FAFB), surface = Color(0xFFF7FAFB),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF7DD3E5), onPrimary = Color(0xFF00363F),
    primaryContainer = Color(0xFF004E5B), onPrimaryContainer = Color(0xFFCFF1F7),
    background = Color(0xFF0F1416), surface = Color(0xFF0F1416),
)

/** Semantic status colours that stay readable in both themes. */
@Immutable
data class StatusColors(val ok: Color, val okContainer: Color, val warn: Color, val warnContainer: Color, val bad: Color, val muted: Color)

private val LightStatus = StatusColors(Color(0xFF15803D), Color(0xFFDCFCE7), Color(0xFFB45309), Color(0xFFFEF3C7), Color(0xFFB91C1C), Color(0xFF64748B))
private val DarkStatus = StatusColors(Color(0xFF4ADE80), Color(0xFF14361F), Color(0xFFFBBF24), Color(0xFF3B2F0B), Color(0xFFF87171), Color(0xFF94A3B8))

val LocalStatusColors = staticCompositionLocalOf { LightStatus }

@Composable
fun BalearicTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme: ColorScheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalStatusColors provides if (dark) DarkStatus else LightStatus) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
