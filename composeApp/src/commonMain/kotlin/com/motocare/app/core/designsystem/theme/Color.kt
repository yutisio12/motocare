package com.motocare.app.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** Raw palette extracted from references/motocare_design_system.md. */
object MotoCarePalette {
    val Primary = Color(0xFFFFFFFF)
    val OnPrimary = Color(0xFF1B1B1B)
    val PrimaryContainer = Color(0xFFD4D4D4)
    val OnPrimaryContainer = Color(0xFF000000)

    val Secondary = Color(0xFFC6C6C6)
    val OnSecondary = Color(0xFF1B1B1B)
    val SecondaryContainer = Color(0xFF474747)
    val OnSecondaryContainer = Color(0xFFE2E2E2)

    val Surface = Color(0xFF131313)
    val SurfaceContainerLow = Color(0xFF1B1B1B)
    val SurfaceContainer = Color(0xFF1F1F1F)
    val SurfaceContainerHigh = Color(0xFF2A2A2A)
    val SurfaceContainerHighest = Color(0xFF353535)
    val OnSurface = Color(0xFFE2E2E2)
    val OnSurfaceVariant = Color(0xFFC6C6C6)
    val Outline = Color(0xFF919191)
    val OutlineVariant = Color(0xFF474747)

    val Safe = Color(0xFFE2E2E2)
    val OnSafe = Color(0xFF1B1B1B)
    val SafeContainer = Color(0xFF2A2A2A)
    val OnSafeContainer = Color(0xFFE2E2E2)

    val Warning = Color(0xFFABABAB)
    val OnWarning = Color(0xFF1B1B1B)
    val WarningContainer = Color(0xFF353535)
    val OnWarningContainer = Color(0xFFF1F1F1)

    val Error = Color(0xFFFFFFFF)
    val OnError = Color(0xFF1B1B1B)
    val ErrorContainer = Color(0xFF474747)
    val OnErrorContainer = Color(0xFFFFFFFF)
}

@Immutable
data class MotoCareStatusColors(
    val safe: Color,
    val onSafe: Color,
    val safeContainer: Color,
    val onSafeContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val error: Color,
    val onError: Color,
    val errorContainer: Color,
    val onErrorContainer: Color,
)

internal val DarkMotoCareStatusColors = MotoCareStatusColors(
    safe = MotoCarePalette.Safe,
    onSafe = MotoCarePalette.OnSafe,
    safeContainer = MotoCarePalette.SafeContainer,
    onSafeContainer = MotoCarePalette.OnSafeContainer,
    warning = MotoCarePalette.Warning,
    onWarning = MotoCarePalette.OnWarning,
    warningContainer = MotoCarePalette.WarningContainer,
    onWarningContainer = MotoCarePalette.OnWarningContainer,
    error = MotoCarePalette.Error,
    onError = MotoCarePalette.OnError,
    errorContainer = MotoCarePalette.ErrorContainer,
    onErrorContainer = MotoCarePalette.OnErrorContainer,
)
