package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Primary editorial ink palette
val InkNavy = Color(0xFF1B3B5A)
val InkNavyDark = Color(0xFF102438)
val WarmIvory = Color(0xFFF8F7F4)
val PurePaper = Color(0xFFFFFDF9)
val CoralAmber = Color(0xFFFF6B4A)
val SageTeal = Color(0xFF2A9D8F)
val RoyalViolet = Color(0xFF5E5CE6)
val EmeraldPine = Color(0xFF1E7F5C)

// Light Surface & Ink tokens
val SlateText = Color(0xFF161C24)
val SlateSubtext = Color(0xFF586370)
val WarmOutline = Color(0xFFE3DFD7)
val WarmSurfaceVariant = Color(0xFFEEECE6)

// Dark & AMOLED tokens
val DarkCanvas = Color(0xFF11151B)
val DarkCard = Color(0xFF1A2029)
val DarkCardElevated = Color(0xFF222A36)
val AmoledBlack = Color(0xFF000000)
val AmoledCard = Color(0xFF0D1014)

// Note Card Color Palette (works nicely in Light & Dark via adaptive tinting)
data class NoteColorOption(
    val key: String,
    val labelEn: String,
    val labelHi: String,
    val lightColor: Color,
    val darkColor: Color,
    val hex: String,
    val swatchColor: Color
)

val NoteColorPalette = listOf(
    NoteColorOption("PAPER", "Ivory Paper", "हाथीदांत", Color(0xFFFFFDF9), Color(0xFF1B212A), "#FFFDF9", Color(0xFFF3EBDD)),
    NoteColorOption("SAND", "Warm Sand", "हल्का रेत", Color(0xFFFFF4DC), Color(0xFF2B2418), "#FFF4DC", Color(0xFFF2C96B)),
    NoteColorOption("CORAL", "Soft Coral", "कोमल कोरल", Color(0xFFFFEAE4), Color(0xFF331D1A), "#FFEAE4", Color(0xFFF2967F)),
    NoteColorOption("MINT", "Sage Mint", "सेज मिंट", Color(0xFFE4F6F1), Color(0xFF172C27), "#E4F6F1", Color(0xFF72CEB6)),
    NoteColorOption("SKY", "Mist Blue", "मिस्ट ब्लू", Color(0xFFE6F0FA), Color(0xFF172433), "#E6F0FA", Color(0xFF7EB4EC)),
    NoteColorOption("LAVENDER", "Dusk Lavender", "लैवेंडर", Color(0xFFEEEBFF), Color(0xFF242038), "#EEEBFF", Color(0xFFA799F0)),
    NoteColorOption("ROSE", "Blush Rose", "ब्लश रोज़", Color(0xFFFCE8F1), Color(0xFF321D28), "#FCE8F1", Color(0xFFEE8DB6)),
    NoteColorOption("SLATE", "Graphite", "ग्रेफाइट", Color(0xFFECEFF3), Color(0xFF222730), "#ECEFF3", Color(0xFF8C99AC))
)

fun noteCardColorForHex(hex: String, isDark: Boolean): Color {
    val found = NoteColorPalette.firstOrNull { it.hex.equals(hex, ignoreCase = true) }
    return if (found != null) {
        if (isDark) found.darkColor else found.lightColor
    } else {
        if (isDark) DarkCard else PurePaper
    }
}

enum class AccentPreset(val key: String, val labelEn: String, val labelHi: String, val primary: Color, val secondary: Color) {
    INK_NAVY("INK_NAVY", "Editorial Ink", "एडिटोरियल इंक", InkNavy, CoralAmber),
    CORAL_AMBER("CORAL_AMBER", "Coral Amber", "कोरल एम्बर", Color(0xFFD94E34), InkNavy),
    SAGE_TEAL("SAGE_TEAL", "Sage Teal", "सेज टील", Color(0xFF1B7F73), CoralAmber),
    ROYAL_VIOLET("ROYAL_VIOLET", "Royal Indigo", "रॉयल इंडिगो", RoyalViolet, SageTeal),
    EMERALD_PINE("EMERALD_PINE", "Emerald Pine", "एमराल्ड पाइन", EmeraldPine, Color(0xFFD97706));

    companion object {
        fun fromKey(key: String): AccentPreset = entries.firstOrNull { it.key == key } ?: INK_NAVY
    }
}

enum class ThemeMode(val key: String) {
    SYSTEM("SYSTEM"),
    LIGHT("LIGHT"),
    DARK("DARK"),
    AMOLED("AMOLED");

    companion object {
        fun fromKey(key: String): ThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}
