package com.motocare.app.core.designsystem.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val MotoCareDarkColorScheme = darkColorScheme(
    primary = MotoCarePalette.Primary,
    onPrimary = MotoCarePalette.OnPrimary,
    primaryContainer = MotoCarePalette.PrimaryContainer,
    onPrimaryContainer = MotoCarePalette.OnPrimaryContainer,
    inversePrimary = MotoCarePalette.SecondaryContainer,

    secondary = MotoCarePalette.Secondary,
    onSecondary = MotoCarePalette.OnSecondary,
    secondaryContainer = MotoCarePalette.SecondaryContainer,
    onSecondaryContainer = MotoCarePalette.OnSecondaryContainer,

    tertiary = MotoCarePalette.Secondary,
    onTertiary = MotoCarePalette.OnSecondary,
    tertiaryContainer = MotoCarePalette.SecondaryContainer,
    onTertiaryContainer = MotoCarePalette.OnSecondaryContainer,

    background = MotoCarePalette.Surface,
    onBackground = MotoCarePalette.OnSurface,

    surface = MotoCarePalette.Surface,
    onSurface = MotoCarePalette.OnSurface,
    surfaceVariant = MotoCarePalette.SurfaceContainerHigh,
    onSurfaceVariant = MotoCarePalette.OnSurfaceVariant,
    surfaceTint = MotoCarePalette.Surface,
    inverseSurface = MotoCarePalette.OnSurface,
    inverseOnSurface = MotoCarePalette.OnPrimary,

    error = MotoCarePalette.Error,
    onError = MotoCarePalette.OnError,
    errorContainer = MotoCarePalette.ErrorContainer,
    onErrorContainer = MotoCarePalette.OnErrorContainer,

    outline = MotoCarePalette.Outline,
    outlineVariant = MotoCarePalette.OutlineVariant,
    scrim = MotoCarePalette.Surface,

    surfaceBright = MotoCarePalette.SurfaceContainerHighest,
    surfaceDim = MotoCarePalette.Surface,
    surfaceContainerLowest = MotoCarePalette.Surface,
    surfaceContainerLow = MotoCarePalette.SurfaceContainerLow,
    surfaceContainer = MotoCarePalette.SurfaceContainer,
    surfaceContainerHigh = MotoCarePalette.SurfaceContainerHigh,
    surfaceContainerHighest = MotoCarePalette.SurfaceContainerHighest,
)

private val MotoCareShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Immutable
data class MotoCareSpacing(
    val gutterXs: Dp = 4.dp,
    val gutterSm: Dp = 8.dp,
    val cardGap: Dp = 12.dp,
    val pageMargin: Dp = 16.dp,
    val gutterLg: Dp = 20.dp,
    val gutterXl: Dp = 24.dp,
    val section: Dp = 32.dp,
    val bottomContentClearance: Dp = 96.dp,
)

@Immutable
data class MotoCareMotion(
    val stateChangeMillis: Int = 100,
    val surfaceEnterMillis: Int = 220,
    val surfaceExitMillis: Int = 150,
    val stateChangeEasing: Easing = CubicBezierEasing(0f, 0f, 0.58f, 1f),
    val surfaceEnterEasing: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f),
    val surfaceExitEasing: Easing = CubicBezierEasing(0.3f, 0f, 1f, 1f),
) {
    fun <T> stateChangeSpec(): TweenSpec<T> =
        tween(durationMillis = stateChangeMillis, easing = stateChangeEasing)

    fun <T> surfaceEnterSpec(): TweenSpec<T> =
        tween(durationMillis = surfaceEnterMillis, easing = surfaceEnterEasing)

    fun <T> surfaceExitSpec(): TweenSpec<T> =
        tween(durationMillis = surfaceExitMillis, easing = surfaceExitEasing)
}

/** Gradient tokens mirrored from the linear-gradient classes used in the references. */
object MotoCareGradients {
    val heroDiagonal: Brush = Brush.linearGradient(
        listOf(
            MotoCarePalette.SurfaceContainerHigh,
            MotoCarePalette.SurfaceContainer,
            MotoCarePalette.SurfaceContainerLow,
        ),
    )

    val featureDiagonal: Brush = Brush.linearGradient(
        listOf(
            MotoCarePalette.SurfaceContainerHighest,
            MotoCarePalette.SurfaceContainer,
            MotoCarePalette.SurfaceContainerLow,
        ),
    )

    val distanceHorizontal: Brush = Brush.horizontalGradient(
        listOf(
            MotoCarePalette.SurfaceContainerHighest,
            MotoCarePalette.SurfaceContainer,
            MotoCarePalette.SurfaceContainerLow,
        ),
    )

    val elevatedCard: Brush = Brush.verticalGradient(
        listOf(MotoCarePalette.SurfaceContainerHigh, MotoCarePalette.SurfaceContainer),
    )

    val sheet: Brush = Brush.verticalGradient(
        listOf(MotoCarePalette.SurfaceContainerHigh, MotoCarePalette.SurfaceContainer),
    )

    val card: Brush = Brush.verticalGradient(
        listOf(MotoCarePalette.SurfaceContainer, MotoCarePalette.SurfaceContainerLow),
    )

    val cardHorizontal: Brush = Brush.horizontalGradient(
        listOf(MotoCarePalette.SurfaceContainer, MotoCarePalette.SurfaceContainerLow),
    )

    val cta: Brush = Brush.horizontalGradient(
        listOf(MotoCarePalette.Primary, MotoCarePalette.PrimaryContainer),
    )

    val stopButton: Brush = Brush.verticalGradient(
        listOf(MotoCarePalette.Primary, MotoCarePalette.PrimaryContainer),
    )

    val progress: Brush = Brush.horizontalGradient(
        listOf(MotoCarePalette.OnSurfaceVariant, MotoCarePalette.Primary),
    )

    val footer: Brush = Brush.horizontalGradient(
        listOf(MotoCarePalette.SurfaceContainerHigh, MotoCarePalette.SurfaceContainer),
    )

    val logicBanner: Brush = Brush.horizontalGradient(
        listOf(MotoCarePalette.SurfaceContainerHighest, MotoCarePalette.SurfaceContainerHigh),
    )
}

internal val LocalMotoCareStatusColors = staticCompositionLocalOf { DarkMotoCareStatusColors }
internal val LocalMotoCareSpacing = staticCompositionLocalOf { MotoCareSpacing() }
internal val LocalMotoCareMotion = staticCompositionLocalOf { MotoCareMotion() }
internal val LocalMotoCareTypography = staticCompositionLocalOf<MotoCareTypography> {
    error("MotoCareTheme is not provided")
}

@Composable
fun MotoCareTheme(content: @Composable () -> Unit) {
    val fonts = rememberMotoCareFonts()
    val typography = rememberMotoCareTypography(fonts)
    val materialTypography = remember(typography) { typography.toMaterialTypography() }
    val spacing = remember { MotoCareSpacing() }
    val motion = remember { MotoCareMotion() }

    CompositionLocalProvider(
        LocalMotoCareStatusColors provides DarkMotoCareStatusColors,
        LocalMotoCareTypography provides typography,
        LocalMotoCareSpacing provides spacing,
        LocalMotoCareMotion provides motion,
    ) {
        MaterialTheme(
            colorScheme = MotoCareDarkColorScheme,
            typography = materialTypography,
            shapes = MotoCareShapes,
            content = content,
        )
    }
}

/** Access point for MotoCare-specific tokens that Material 3 does not model. */
object MotoCareTheme {
    val colors: ColorScheme
        @Composable
        @ReadOnlyComposable
        get() = MaterialTheme.colorScheme

    val statusColors: MotoCareStatusColors
        @Composable
        @ReadOnlyComposable
        get() = LocalMotoCareStatusColors.current

    val typography: MotoCareTypography
        @Composable
        @ReadOnlyComposable
        get() = LocalMotoCareTypography.current

    val spacing: MotoCareSpacing
        @Composable
        @ReadOnlyComposable
        get() = LocalMotoCareSpacing.current

    val motion: MotoCareMotion
        @Composable
        @ReadOnlyComposable
        get() = LocalMotoCareMotion.current

    val gradients: MotoCareGradients
        get() = MotoCareGradients

    val shapes: Shapes
        @Composable
        @ReadOnlyComposable
        get() = MaterialTheme.shapes
}
