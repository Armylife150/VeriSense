package com.example.ui.theme

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val VeriSenseColorScheme = darkColorScheme(
    primary = CyanPulse,
    onPrimary = ObsidianVoid,
    primaryContainer = CyanContainer,
    onPrimaryContainer = CyanPulse,
    secondary = EmeraldSignal,
    onSecondary = ObsidianVoid,
    secondaryContainer = EmeraldContainer,
    onSecondaryContainer = EmeraldSignal,
    tertiary = CyberMagenta,
    onTertiary = ObsidianVoid,
    tertiaryContainer = CyberMagentaContainer,
    onTertiaryContainer = CyberMagenta,
    error = CrimsonAlert,
    onError = SlateTextPrimary,
    errorContainer = CrimsonContainer,
    onErrorContainer = CrimsonAlert,
    background = ObsidianVoid,
    onBackground = SlateTextPrimary,
    surface = ObsidianSurface,
    onSurface = SlateTextPrimary,
    surfaceVariant = ObsidianElevated,
    onSurfaceVariant = SlateTextSecondary,
    outline = ObsidianBorder,
    outlineVariant = SlateTextTertiary
)

private val VeriSenseShapes = Shapes(
    small = CutCornerShape(topStart = 8.dp, topEnd = 2.dp, bottomEnd = 8.dp, bottomStart = 2.dp),
    medium = CutCornerShape(topStart = 14.dp, topEnd = 4.dp, bottomEnd = 14.dp, bottomStart = 4.dp),
    large = CutCornerShape(topStart = 20.dp, topEnd = 4.dp, bottomEnd = 20.dp, bottomStart = 4.dp),
    extraLarge = CutCornerShape(topStart = 24.dp, topEnd = 6.dp, bottomEnd = 24.dp, bottomStart = 6.dp)
)

@Composable
fun VeriSenseTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = VeriSenseColorScheme,
        typography = VeriSenseTypography,
        shapes = VeriSenseShapes,
        content = content
    )
}
