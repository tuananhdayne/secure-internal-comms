package com.atbm.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Bảng màu sáng, trùng với giao diện web (frontend/templates/base.html).
// Giữ tên biến cũ (…Dark) để không phải đổi toàn bộ màn hình.
val BgDark = Color(0xFFF8FAFC)
val CardDark = Color(0xFFFFFFFF)
val BorderDark = Color(0xFFE2E8F0)
val TextPrimary = Color(0xFF0F172A)
val TextSecondary = Color(0xFF475569)

val AccentCyan = Color(0xFF2547D0)
val AccentBlue = Color(0xFF2547D0)
val AccentGreen = Color(0xFF059669)
val AccentRed = Color(0xFFDC2626)
val AccentAmber = Color(0xFFB45309)
val MineBubble = Color(0xFFDBEAFE)

private val AtbmColorScheme = lightColorScheme(
    primary = AccentBlue,
    onPrimary = Color.White,
    primaryContainer = MineBubble,
    secondary = AccentBlue,
    onSecondary = Color.White,
    secondaryContainer = MineBubble,
    background = BgDark,
    surface = CardDark,
    surfaceVariant = Color(0xFFF1F5F9),
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    onSurfaceVariant = TextSecondary,
    outline = Color(0xFFCBD5E1),
    error = AccentRed,
    onError = Color.White
)

@Composable
fun AtbmTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AtbmColorScheme,
        content = content
    )
}
