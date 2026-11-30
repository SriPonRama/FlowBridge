package com.flowbridge.companion.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val BackgroundDark = Color(0xFF0A0F18)
val SurfaceDark = Color(0xFF121926)
val SurfaceElevatedDark = Color(0xFF1A2334)
val BorderSubtleDark = Color(0xFF273247)
val TextPrimaryDark = Color(0xFFF1F5F9)
val TextSecondaryDark = Color(0xFF94A3B8)
val AccentCyan = Color(0xFF38BDF8)
val AccentEmerald = Color(0xFF10B981)
val AccentAmber = Color(0xFFF59E0B)
val AccentRose = Color(0xFFF43F5E)
val WhatsAppGreen = Color(0xFF25D366)

private val FlowBridgeDarkColorScheme = darkColorScheme(
    primary = AccentCyan,
    onPrimary = Color(0xFF04131D),
    primaryContainer = Color(0xFF0E344B),
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = AccentEmerald,
    onSecondary = Color(0xFF032116),
    secondaryContainer = Color(0xFF0B3B2B),
    onSecondaryContainer = Color(0xFFA7F3D0),
    tertiary = AccentAmber,
    background = BackgroundDark,
    onBackground = TextPrimaryDark,
    surface = SurfaceDark,
    onSurface = TextPrimaryDark,
    surfaceVariant = SurfaceElevatedDark,
    onSurfaceVariant = TextSecondaryDark,
    outline = BorderSubtleDark,
    error = AccentRose,
)

private val FlowBridgeTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.2).sp,
        color = TextPrimaryDark,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        color = TextPrimaryDark,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = TextPrimaryDark,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = TextSecondaryDark,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.2.sp,
    ),
)

@Composable
fun FlowBridgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = FlowBridgeDarkColorScheme,
        typography = FlowBridgeTypography,
        content = content,
    )
}
