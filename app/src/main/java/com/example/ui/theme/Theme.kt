package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

data class RzxSemanticColors(
    val fast: Color,
    val fastContainer: Color,
    val warn: Color,
    val warnContainer: Color,
    val subtleBorder: Color,
    val textMuted: Color,
)

val LocalRzxColors = staticCompositionLocalOf {
    RzxSemanticColors(
        fast = EmeraldFast,
        fastContainer = EmeraldContainerDark,
        warn = AmberWarn,
        warnContainer = AmberContainerDark,
        subtleBorder = ObsidianOutlineSubtle,
        textMuted = TextMutedDark,
    )
}

private val RzxDarkColorScheme = darkColorScheme(
    primary = CyanVelocity,
    onPrimary = Color(0xFF041A21),
    primaryContainer = CyanContainerDark,
    onPrimaryContainer = CyanOnContainerDark,
    secondary = EmeraldFast,
    onSecondary = Color(0xFF022C22),
    secondaryContainer = EmeraldContainerDark,
    onSecondaryContainer = EmeraldOnContainerDark,
    tertiary = AmberWarn,
    onTertiary = Color(0xFF2B1300),
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = ObsidianSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceHigh,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    surfaceContainerHighest = Color(0xFF2B364B),
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineSubtle,
    error = CoralError,
    onError = Color(0xFF2D0404),
    errorContainer = CoralContainerDark,
    onErrorContainer = Color(0xFFFECACA),
)

private val RzxLightColorScheme = lightColorScheme(
    primary = CyanPrimaryLight,
    onPrimary = Color.White,
    primaryContainer = CyanContainerLight,
    onPrimaryContainer = CyanOnContainerLight,
    secondary = EmeraldLight,
    onSecondary = Color.White,
    secondaryContainer = EmeraldContainerLight,
    onSecondaryContainer = Color(0xFF064E3B),
    tertiary = Color(0xFFB45309),
    onTertiary = Color.White,
    background = LightBg,
    onBackground = TextPrimaryLight,
    surface = LightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = LightSurfaceHigh,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLowest = LightBg,
    surfaceContainerLow = LightSurface,
    surfaceContainer = LightSurfaceHigh,
    surfaceContainerHigh = LightSurfaceHighest,
    surfaceContainerHighest = Color(0xFFCBD5E1),
    outline = LightOutline,
    outlineVariant = Color(0xFFE2E8F0),
    error = CoralErrorLight,
    onError = Color.White,
    errorContainer = CoralContainerLight,
    onErrorContainer = Color(0xFF7F1D1D),
)

val RzxShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun RzxIaTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) RzxDarkColorScheme else RzxLightColorScheme
    val semanticColors = if (darkTheme) {
        RzxSemanticColors(
            fast = EmeraldFast,
            fastContainer = EmeraldContainerDark,
            warn = AmberWarn,
            warnContainer = AmberContainerDark,
            subtleBorder = ObsidianOutlineSubtle,
            textMuted = TextMutedDark,
        )
    } else {
        RzxSemanticColors(
            fast = EmeraldLight,
            fastContainer = EmeraldContainerLight,
            warn = Color(0xFFB45309),
            warnContainer = Color(0xFFFEF3C7),
            subtleBorder = Color(0xFFE2E8F0),
            textMuted = TextSecondaryLight,
        )
    }

    CompositionLocalProvider(LocalRzxColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = RzxTypography,
            shapes = RzxShapes,
            content = content,
        )
    }
}
