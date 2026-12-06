package com.notarium.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import com.notarium.app.data.model.NotariumThemeMode

data class NotariumPalette(
    val cream: Color,
    val beige: Color,
    val surface: Color,
    val sand: Color,
    val accent: Color,
    val accentHover: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val danger: Color,
    val success: Color,
    val warning: Color,
    val isDark: Boolean
)

val DefaultPalette = NotariumPalette(
    cream = Color(0xFFFAF7F2),
    beige = Color(0xFFF3EDE2),
    surface = Color(0xFFFFFFFF),
    sand = Color(0xFFE8DFD1),
    accent = Color(0xFFD98A6C),
    accentHover = Color(0xFFC8785A),
    textPrimary = Color(0xFF2D2A26),
    textMuted = Color(0xFF7A7267),
    danger = Color(0xFFDC2626),
    success = Color(0xFF10B981),
    warning = Color(0xFFD97706),
    isDark = false
)

val SagePalette = NotariumPalette(
    cream = Color(0xFFF6F7F2),
    beige = Color(0xFFECEFE6),
    surface = Color(0xFFFFFFFF),
    sand = Color(0xFFDCE2D3),
    accent = Color(0xFF7D9B76),
    accentHover = Color(0xFF698662),
    textPrimary = Color(0xFF272B26),
    textMuted = Color(0xFF6C736A),
    danger = Color(0xFFDC2626),
    success = Color(0xFF10B981),
    warning = Color(0xFFD97706),
    isDark = false
)

val PeachPalette = NotariumPalette(
    cream = Color(0xFFFDF6F0),
    beige = Color(0xFFF7EAE0),
    surface = Color(0xFFFFFFFF),
    sand = Color(0xFFEAD8CA),
    accent = Color(0xFFC97B63),
    accentHover = Color(0xFFB56850),
    textPrimary = Color(0xFF302824),
    textMuted = Color(0xFF827168),
    danger = Color(0xFFDC2626),
    success = Color(0xFF10B981),
    warning = Color(0xFFD97706),
    isDark = false
)

val CocoaPalette = NotariumPalette(
    cream = Color(0xFF231F1D),
    beige = Color(0xFF1B1816),
    surface = Color(0xFF2C2724),
    sand = Color(0xFF3A332F),
    accent = Color(0xFFE09679),
    accentHover = Color(0xFFEBAA90),
    textPrimary = Color(0xFFF2EBE1),
    textMuted = Color(0xFFA3988C),
    danger = Color(0xFFF87171),
    success = Color(0xFF34D399),
    warning = Color(0xFFFBBF24),
    isDark = true
)

val OceanPalette = NotariumPalette(
    cream = Color(0xFFF4F8FC),
    beige = Color(0xFFE7EFF8),
    surface = Color(0xFFFFFFFF),
    sand = Color(0xFFD0DFEE),
    accent = Color(0xFF2563EB),
    accentHover = Color(0xFF1D4ED8),
    textPrimary = Color(0xFF172536),
    textMuted = Color(0xFF5D728A),
    danger = Color(0xFFDC2626),
    success = Color(0xFF10B981),
    warning = Color(0xFFD97706),
    isDark = false
)

val LavenderPalette = NotariumPalette(
    cream = Color(0xFFF7F5FF),
    beige = Color(0xFFEDE8FF),
    surface = Color(0xFFFFFFFF),
    sand = Color(0xFFDCD3FA),
    accent = Color(0xFF7C3AED),
    accentHover = Color(0xFF6D28D9),
    textPrimary = Color(0xFF241B3A),
    textMuted = Color(0xFF6C6287),
    danger = Color(0xFFDC2626),
    success = Color(0xFF10B981),
    warning = Color(0xFFD97706),
    isDark = false
)

val MidnightPalette = NotariumPalette(
    cream = Color(0xFF0F172A),
    beige = Color(0xFF162036),
    surface = Color(0xFF1E293B),
    sand = Color(0xFF334155),
    accent = Color(0xFF38BDF8),
    accentHover = Color(0xFF7DD3FC),
    textPrimary = Color(0xFFF1F5F9),
    textMuted = Color(0xFF94A3B8),
    danger = Color(0xFFF87171),
    success = Color(0xFF34D399),
    warning = Color(0xFFFBBF24),
    isDark = true
)

val EmeraldPalette = NotariumPalette(
    cream = Color(0xFF0D1B17),
    beige = Color(0xFF132620),
    surface = Color(0xFF19322A),
    sand = Color(0xFF26473D),
    accent = Color(0xFF10B981),
    accentHover = Color(0xFF34D399),
    textPrimary = Color(0xFFECFDF5),
    textMuted = Color(0xFF8FB3A6),
    danger = Color(0xFFF87171),
    success = Color(0xFF34D399),
    warning = Color(0xFFFBBF24),
    isDark = true
)

fun paletteFor(mode: NotariumThemeMode): NotariumPalette = when (mode) {
    NotariumThemeMode.DEFAULT -> DefaultPalette
    NotariumThemeMode.SAGE -> SagePalette
    NotariumThemeMode.PEACH -> PeachPalette
    NotariumThemeMode.COCOA -> CocoaPalette
    NotariumThemeMode.OCEAN -> OceanPalette
    NotariumThemeMode.LAVENDER -> LavenderPalette
    NotariumThemeMode.MIDNIGHT -> MidnightPalette
    NotariumThemeMode.EMERALD -> EmeraldPalette
}

val LocalNotariumPalette = staticCompositionLocalOf { DefaultPalette }

private val NotariumTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 32.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 25.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

@Composable
fun NotariumTheme(
    mode: NotariumThemeMode,
    uiScale: Float = 1.0f,
    content: @Composable () -> Unit
) {
    val palette = paletteFor(mode)
    val baseDensity = LocalDensity.current
    val scaledDensity = Density(
        density = baseDensity.density * uiScale.coerceIn(0.85f, 1.40f),
        fontScale = baseDensity.fontScale
    )
    val colorScheme = if (palette.isDark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            background = palette.cream,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.beige,
            onSurfaceVariant = palette.textMuted,
            outline = palette.sand,
            error = palette.danger
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            background = palette.cream,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.beige,
            onSurfaceVariant = palette.textMuted,
            outline = palette.sand,
            error = palette.danger
        )
    }

    CompositionLocalProvider(
        LocalNotariumPalette provides palette,
        LocalDensity provides scaledDensity
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = NotariumTypography,
            content = content
        )
    }
}
