package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

@Immutable
data class SemanticColors(
    val rawSignalBg: Color,
    val rawSignalFg: Color,
    val deviceEstimateBg: Color,
    val deviceEstimateFg: Color,
    val userObservationBg: Color,
    val userObservationFg: Color,
    val clinicalRecordBg: Color,
    val clinicalRecordFg: Color,
    val cautionBg: Color,
    val cautionFg: Color
)

private val LightSemanticColors = SemanticColors(
    rawSignalBg = RawSignalBgLight,
    rawSignalFg = RawSignalFgLight,
    deviceEstimateBg = DeviceEstimateBgLight,
    deviceEstimateFg = DeviceEstimateFgLight,
    userObservationBg = UserObservationBgLight,
    userObservationFg = UserObservationFgLight,
    clinicalRecordBg = ClinicalRecordBgLight,
    clinicalRecordFg = ClinicalRecordFgLight,
    cautionBg = CautionAmberBgLight,
    cautionFg = CautionAmberFgLight
)

private val DarkSemanticColors = SemanticColors(
    rawSignalBg = RawSignalBgDark,
    rawSignalFg = RawSignalFgDark,
    deviceEstimateBg = DeviceEstimateBgDark,
    deviceEstimateFg = DeviceEstimateFgDark,
    userObservationBg = UserObservationBgDark,
    userObservationFg = UserObservationFgDark,
    clinicalRecordBg = ClinicalRecordBgDark,
    clinicalRecordFg = ClinicalRecordFgDark,
    cautionBg = CautionAmberBgDark,
    cautionFg = CautionAmberFgDark
)

val LocalSemanticColors = staticCompositionLocalOf { LightSemanticColors }

private val LightColorScheme = lightColorScheme(
    primary = ForestSage,
    onPrimary = WarmCream,
    primaryContainer = EucalyptusWash,
    onPrimaryContainer = DeepPine,
    secondary = Terracotta,
    onSecondary = Color(0xFFFFF8F4),
    secondaryContainer = SoftClay,
    onSecondaryContainer = DarkUmber,
    tertiary = ClinicalSlate,
    onTertiary = Color(0xFFF5F9FC),
    tertiaryContainer = MistBlue,
    onTertiaryContainer = DeepNavySlate,
    background = LinenBackground,
    onBackground = CharcoalMoss,
    surface = LinenBackground,
    onSurface = CharcoalMoss,
    surfaceVariant = SandstoneSurface,
    onSurfaceVariant = MutedMoss,
    surfaceContainerLowest = SurfaceLowestLight,
    surfaceContainerLow = SurfaceLowLight,
    surfaceContainer = SurfaceDefaultLight,
    surfaceContainerHigh = SurfaceHighLight,
    surfaceContainerHighest = SurfaceHighestLight,
    outline = OutlineLight,
    outlineVariant = OutlineVariantLight,
    error = ErrorBrick,
    onError = Color.White,
    errorContainer = ErrorWash,
    onErrorContainer = OnErrorWash
)

private val DarkColorScheme = darkColorScheme(
    primary = SageDark,
    onPrimary = OnSageDark,
    primaryContainer = SageContainerDark,
    onPrimaryContainer = OnSageContainerDark,
    secondary = TerracottaDark,
    onSecondary = OnTerracottaDark,
    secondaryContainer = TerracottaContainerDark,
    onSecondaryContainer = OnTerracottaContainerDark,
    tertiary = SlateDark,
    onTertiary = OnSlateDark,
    tertiaryContainer = SlateContainerDark,
    onTertiaryContainer = OnSlateContainerDark,
    background = NightForestBg,
    onBackground = NightForestText,
    surface = NightForestBg,
    onSurface = NightForestText,
    surfaceVariant = SurfaceHighDark,
    onSurfaceVariant = NightForestMuted,
    surfaceContainerLowest = SurfaceLowestDark,
    surfaceContainerLow = SurfaceLowDark,
    surfaceContainer = SurfaceDefaultDark,
    surfaceContainerHigh = SurfaceHighDark,
    surfaceContainerHighest = SurfaceHighestDark,
    outline = OutlineDark,
    outlineVariant = OutlineVariantDark,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark
)

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun HealthCoachTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }
    }

    CompositionLocalProvider(LocalSemanticColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = AppShapes,
            content = content
        )
    }
}

object HealthCoachColors {
    val semantic: SemanticColors
        @Composable get() = LocalSemanticColors.current
}
