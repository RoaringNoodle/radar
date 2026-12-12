package com.roaringnoodle.radar.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import com.roaringnoodle.radar.model.SignalKind

object Palette {
    val Bg = Color(0xFF04080A)
    val Surface = Color(0xFF0A1114)
    val SurfaceHigh = Color(0xFF111B1F)
    val Outline = Color(0xFF1B2A2F)
    val Grid = Color(0xFF1E3B39)
    val Sweep = Color(0xFF7CF5DC)
    val Text = Color(0xFFE4EFEE)
    val TextDim = Color(0xFF7D9096)
    val TextFaint = Color(0xFF46575C)

    val Bluetooth = Color(0xFF3FD8FF)
    val Wifi = Color(0xFF59F28F)
    val Network = Color(0xFFFFB648)
    val Cell = Color(0xFFFF6AA8)
    val Nfc = Color(0xFFF2F6F7)
    val Satellite = Color(0xFFAE93FF)
    val Alert = Color(0xFFFF4F4F)
}

val Mono: FontFamily = FontFamily.Monospace

fun SignalKind.color(): Color = when (this) {
    SignalKind.BLUETOOTH -> Palette.Bluetooth
    SignalKind.WIFI -> Palette.Wifi
    SignalKind.NETWORK -> Palette.Network
    SignalKind.CELL -> Palette.Cell
    SignalKind.NFC -> Palette.Nfc
}

@Composable
fun RadarTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Sweep,
            onPrimary = Palette.Bg,
            secondary = Palette.Bluetooth,
            background = Palette.Bg,
            onBackground = Palette.Text,
            surface = Palette.Surface,
            onSurface = Palette.Text,
            surfaceVariant = Palette.SurfaceHigh,
            onSurfaceVariant = Palette.TextDim,
            outline = Palette.Outline,
            error = Palette.Alert,
        ),
        content = content,
    )
}
