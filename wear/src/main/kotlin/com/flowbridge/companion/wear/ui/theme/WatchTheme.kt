package com.flowbridge.companion.wear.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.MaterialTheme

val WearBackground = Color(0xFF000000)
val WearSurface = Color(0xFF141B26)
val WearSurfaceBorder = Color(0xFF283448)
val WearAccentCyan = Color(0xFF38BDF8)
val WearAccentEmerald = Color(0xFF10B981)
val WearAccentAmber = Color(0xFFF59E0B)
val WearAccentRose = Color(0xFFF43F5E)
val WearTextPrimary = Color(0xFFF8FAFC)
val WearTextSecondary = Color(0xFF94A3B8)

private val FlowBridgeWearColors = Colors(
    primary = WearAccentCyan,
    primaryVariant = Color(0xFF0284C7),
    secondary = WearAccentEmerald,
    secondaryVariant = Color(0xFF059669),
    background = WearBackground,
    surface = WearSurface,
    error = WearAccentRose,
    onPrimary = Color(0xFF04131D),
    onSecondary = Color(0xFF032116),
    onBackground = WearTextPrimary,
    onSurface = WearTextPrimary,
    onSurfaceVariant = WearTextSecondary,
    onError = Color.White,
)

@Composable
fun FlowBridgeWearTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colors = FlowBridgeWearColors,
        content = content,
    )
}
