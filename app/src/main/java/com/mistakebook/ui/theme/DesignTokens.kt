package com.mistakebook.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
data class AppSpacing(
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp,
    val screen: Dp = 20.dp,
    val section: Dp = 24.dp,
    val control: Dp = 48.dp,
    val contentMaxWidth: Dp = 840.dp
)

@Immutable
data class AppElevation(
    val none: Dp = 0.dp,
    val raised: Dp = 1.dp,
    val overlay: Dp = 3.dp,
    val dialog: Dp = 6.dp
)

@Immutable
data class AppMotion(
    val standard: Easing = FastOutSlowInEasing,
    val emphasized: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f),
    val quickMillis: Int = 120,
    val standardMillis: Int = 220,
    val emphasizedMillis: Int = 320
)

@Immutable
data class AppShapeStyles(
    val field: Shape,
    val card: Shape,
    val sheet: Shape
)

@Immutable
data class AppColorRoles(
    val accent: Color,
    val onAccentContainer: Color,
    val accentSoft: Color,
    val outline: Color,
    val outlineStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val surfaceLow: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val success: Color,
    val successContainer: Color,
    val disabled: Color
)

val LocalAppSpacing = staticCompositionLocalOf { AppSpacing() }
val LocalAppElevation = staticCompositionLocalOf { AppElevation() }
val LocalAppMotion = staticCompositionLocalOf { AppMotion() }
val LocalAppColorRoles = staticCompositionLocalOf {
    AppColorRoles(
        accent = Color.Unspecified,
        onAccentContainer = Color.Unspecified,
        accentSoft = Color.Unspecified,
        outline = Color.Unspecified,
        outlineStrong = Color.Unspecified,
        textPrimary = Color.Unspecified,
        textSecondary = Color.Unspecified,
        textMuted = Color.Unspecified,
        surfaceLow = Color.Unspecified,
        surface = Color.Unspecified,
        surfaceHigh = Color.Unspecified,
        success = Color.Unspecified,
        successContainer = Color.Unspecified,
        disabled = Color.Unspecified
    )
}

@Composable
fun appShapeStyles(): AppShapeStyles = AppShapeStyles(
    field = MaterialTheme.shapes.small,
    card = MaterialTheme.shapes.medium,
    sheet = MaterialTheme.shapes.large
)

@Composable
fun appColors(): AppColorRoles {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    return AppColorRoles(
        accent = scheme.primary,
        onAccentContainer = scheme.onPrimaryContainer,
        accentSoft = scheme.primaryContainer,
        outline = scheme.outlineVariant,
        outlineStrong = scheme.outline,
        textPrimary = scheme.onSurface,
        textSecondary = scheme.onSurfaceVariant,
        textMuted = scheme.onSurfaceVariant.copy(alpha = 0.82f),
        surfaceLow = scheme.surfaceContainerLowest,
        surface = scheme.surfaceContainerLow,
        surfaceHigh = scheme.surfaceContainerHigh,
        success = if (dark) PaperOkDark else PaperOk,
        successContainer = if (dark) PaperOkBgDark else PaperOkBg,
        disabled = scheme.onSurface.copy(alpha = 0.38f)
    )
}

private fun Color.luminance(): Float =
    (0.2126f * red + 0.7152f * green + 0.0722f * blue)
