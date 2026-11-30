package com.flowbridge.companion.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape

/**
 * Core FlowBridge design tokens.
 * Default aesthetic: calm, editorial warm-grey / soft-beige surfaces paired with
 * royal violet actions and restrained muted gold highlights.
 */
object FlowBridgeColors {
    val Violet = Color(0xFF7560A8)
    val VioletPressed = Color(0xFF5D4A8C)
    val VioletTint = Color(0xFFECE7F5)

    val WarmGrey = Color(0xFFF1EFEA)
    val SoftBeige = Color(0xFFE8E0D3)
    val WarmBorder = Color(0xFFDDD4C6)

    val MutedGold = Color(0xFFD5AD62)
    val GoldTint = Color(0xFFF6EFE0)
    val GoldText = Color(0xFF8A6822)

    val Charcoal = Color(0xFF302B38)
    val MutedCharcoal = Color(0xFF6A6373)
    val White = Color(0xFFFFFFFF)

    val Success = Color(0xFF2D6F56)
    val Warning = Color(0xFF9C7122)
    val Error = Color(0xFFB3434E)
}

object FlowBridgeSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
}

object FlowBridgeRadii {
    val sm = 10.dp
    val md = 14.dp
    val lg = 18.dp
    val pill = 999.dp
}

object FlowBridgeElevation {
    val subtle = 1.dp
}

private val FlowBridgeLightColorScheme = lightColorScheme(
    primary = FlowBridgeColors.Violet,
    onPrimary = FlowBridgeColors.White,
    primaryContainer = FlowBridgeColors.VioletTint,
    onPrimaryContainer = FlowBridgeColors.VioletPressed,
    secondary = FlowBridgeColors.SoftBeige,
    onSecondary = FlowBridgeColors.Charcoal,
    secondaryContainer = FlowBridgeColors.SoftBeige,
    onSecondaryContainer = FlowBridgeColors.Charcoal,
    tertiary = FlowBridgeColors.MutedGold,
    onTertiary = FlowBridgeColors.Charcoal,
    tertiaryContainer = FlowBridgeColors.GoldTint,
    onTertiaryContainer = FlowBridgeColors.GoldText,
    background = FlowBridgeColors.WarmGrey,
    onBackground = FlowBridgeColors.Charcoal,
    surface = FlowBridgeColors.White,
    onSurface = FlowBridgeColors.Charcoal,
    surfaceVariant = FlowBridgeColors.SoftBeige,
    onSurfaceVariant = FlowBridgeColors.MutedCharcoal,
    outline = FlowBridgeColors.WarmBorder,
    outlineVariant = FlowBridgeColors.SoftBeige,
    error = FlowBridgeColors.Error,
    onError = FlowBridgeColors.White,
)

private val FlowBridgeTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.4).sp,
        color = FlowBridgeColors.Charcoal,
    ),
    headlineSmall = TextStyle(
        fontSize = 21.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
        color = FlowBridgeColors.Charcoal,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        color = FlowBridgeColors.Charcoal,
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        color = FlowBridgeColors.Charcoal,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = FlowBridgeColors.Charcoal,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = FlowBridgeColors.MutedCharcoal,
    ),
    labelLarge = TextStyle(
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = FlowBridgeColors.Charcoal,
    ),
    labelMedium = TextStyle(
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.2.sp,
    ),
)

private val FlowBridgeShapes = Shapes(
    small = RoundedCornerShape(FlowBridgeRadii.sm),
    medium = RoundedCornerShape(FlowBridgeRadii.md),
    large = RoundedCornerShape(FlowBridgeRadii.lg),
)

@Composable
fun FlowBridgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = FlowBridgeLightColorScheme,
        typography = FlowBridgeTypography,
        shapes = FlowBridgeShapes,
        content = content,
    )
}
