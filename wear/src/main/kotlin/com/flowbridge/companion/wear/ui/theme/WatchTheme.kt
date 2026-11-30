package com.flowbridge.companion.wear.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.MaterialTheme

/**
 * Wear OS palette derived directly from FlowBridge Violet, Charcoal, Soft Beige, and Muted Gold
 * adapted for small high-contrast watch OLED legibility.
 */
object FlowBridgeWearPalette {
    val Violet = Color(0xFF7560A8)
    val VioletSoft = Color(0xFFA795D1)
    val MutedGold = Color(0xFFD5AD62)
    val WarmBeige = Color(0xFFE8E0D3)
    val WarmGrey = Color(0xFFF1EFEA)
    val CharcoalBg = Color(0xFF17141C)
    val CharcoalSurface = Color(0xFF26212E)
    val CharcoalBorder = Color(0xFF3E364A)
    val MutedBeige = Color(0xFFC5BCAE)
    val SageSuccess = Color(0xFF7CC0A3)
    val RoseError = Color(0xFFDE7A84)
}

val WearBackground = FlowBridgeWearPalette.CharcoalBg
val WearSurface = FlowBridgeWearPalette.CharcoalSurface
val WearSurfaceBorder = FlowBridgeWearPalette.CharcoalBorder
val WearAccentCyan = FlowBridgeWearPalette.Violet
val WearAccentEmerald = FlowBridgeWearPalette.SageSuccess
val WearAccentAmber = FlowBridgeWearPalette.MutedGold
val WearAccentRose = FlowBridgeWearPalette.RoseError
val WearTextPrimary = FlowBridgeWearPalette.WarmGrey
val WearTextSecondary = FlowBridgeWearPalette.MutedBeige

private val FlowBridgeWearColors = Colors(
    primary = FlowBridgeWearPalette.Violet,
    primaryVariant = FlowBridgeWearPalette.VioletSoft,
    secondary = FlowBridgeWearPalette.MutedGold,
    secondaryVariant = FlowBridgeWearPalette.WarmBeige,
    background = FlowBridgeWearPalette.CharcoalBg,
    surface = FlowBridgeWearPalette.CharcoalSurface,
    error = FlowBridgeWearPalette.RoseError,
    onPrimary = Color.White,
    onSecondary = FlowBridgeWearPalette.CharcoalBg,
    onBackground = FlowBridgeWearPalette.WarmGrey,
    onSurface = FlowBridgeWearPalette.WarmGrey,
    onSurfaceVariant = FlowBridgeWearPalette.MutedBeige,
    onError = Color.White,
)

@Composable
fun FlowBridgeWearTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colors = FlowBridgeWearColors,
        content = content,
    )
}
