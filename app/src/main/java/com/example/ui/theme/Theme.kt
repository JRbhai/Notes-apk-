package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

val AlineShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun AlineNotesTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accentPreset: AccentPreset = AccentPreset.INK_NAVY,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
        ThemeMode.SYSTEM -> systemDark
    }
    val isAmoled = themeMode == ThemeMode.AMOLED

    val colorScheme = if (useDark) {
        darkColorScheme(
            primary = if (accentPreset == AccentPreset.INK_NAVY) Color(0xFF7CB4E8) else accentPreset.primary,
            onPrimary = Color(0xFF0A141F),
            primaryContainer = if (accentPreset == AccentPreset.INK_NAVY) Color(0xFF1F3B57) else accentPreset.primary.copy(alpha = 0.28f),
            onPrimaryContainer = Color(0xFFE5F1FF),
            secondary = accentPreset.secondary,
            onSecondary = Color.White,
            secondaryContainer = accentPreset.secondary.copy(alpha = 0.22f),
            onSecondaryContainer = Color(0xFFFFE5DF),
            tertiary = SageTeal,
            background = if (isAmoled) AmoledBlack else DarkCanvas,
            onBackground = Color(0xFFECEEF2),
            surface = if (isAmoled) AmoledBlack else DarkCanvas,
            onSurface = Color(0xFFECEEF2),
            surfaceVariant = if (isAmoled) Color(0xFF141920) else DarkCard,
            onSurfaceVariant = Color(0xFFB4BFCE),
            surfaceContainerLow = if (isAmoled) AmoledCard else DarkCard,
            surfaceContainer = if (isAmoled) Color(0xFF12161D) else DarkCardElevated,
            surfaceContainerHigh = if (isAmoled) Color(0xFF1A202B) else Color(0xFF283240),
            surfaceContainerHighest = if (isAmoled) Color(0xFF252E3C) else Color(0xFF303B4B),
            outline = Color(0xFF5A677A),
            outlineVariant = Color(0xFF2E3847)
        )
    } else {
        lightColorScheme(
            primary = accentPreset.primary,
            onPrimary = Color.White,
            primaryContainer = accentPreset.primary.copy(alpha = 0.12f),
            onPrimaryContainer = accentPreset.primary,
            secondary = accentPreset.secondary,
            onSecondary = Color.White,
            secondaryContainer = accentPreset.secondary.copy(alpha = 0.14f),
            onSecondaryContainer = Color(0xFF6B2012),
            tertiary = SageTeal,
            background = WarmIvory,
            onBackground = SlateText,
            surface = WarmIvory,
            onSurface = SlateText,
            surfaceVariant = WarmSurfaceVariant,
            onSurfaceVariant = SlateSubtext,
            surfaceContainerLow = PurePaper,
            surfaceContainer = Color(0xFFF3F1EB),
            outline = WarmOutline
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = AlineShapes,
        content = content
    )
}
