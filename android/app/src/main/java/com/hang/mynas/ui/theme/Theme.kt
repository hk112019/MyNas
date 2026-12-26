package com.hang.mynas.ui.theme

import android.app.Activity
import android.content.ContextWrapper
import android.graphics.drawable.ColorDrawable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

enum class LanStashAppearanceMode {
    SYSTEM,
    FOG,
    INK,
}

/**
 * 与 macOS 端 MacAppearancePalette 同源的浅色（雾白）/ 深色（墨黑）语义色板。
 */
@Immutable
data class LanStashPalette(
    val isDark: Boolean,
    val content: Color,
    val surface: Color,
    val glassTint: Color,
    val card: Color,
    val edge: Color,
    val separator: Color,
    val searchField: Color,
    val previewCanvas: Color,
    val selection: Color,
    val selectionBorder: Color,
    val folderIcon: Color,
    val accent: Color,
)

val FogPalette = LanStashPalette(
    isDark = false,
    content = Color(0xFFF2F6FB),
    surface = Color(0xFFFFFFFF),
    glassTint = Color(0xFFDCEBFF),
    card = Color(0xFF526D8D).copy(alpha = 0.06f),
    edge = Color.White.copy(alpha = 0.78f),
    separator = Color(0xFFDCE2EC),
    searchField = Color.White.copy(alpha = 0.68f),
    previewCanvas = Color(0xFFEBF0F7),
    selection = Color(0xFF526D8D).copy(alpha = 0.16f),
    selectionBorder = Color(0xFF526D8D).copy(alpha = 0.50f),
    folderIcon = Color(0xFF3171CE),
    accent = Color(0xFF1261CD),
)

val InkPalette = LanStashPalette(
    isDark = true,
    content = Color(0xFF0D1521),
    surface = Color(0xFF162233),
    glassTint = Color(0xFF1F2934),
    card = Color(0xFF526D8D).copy(alpha = 0.10f),
    edge = Color.White.copy(alpha = 0.12f),
    separator = Color(0xFF2A3A50),
    searchField = Color.Black.copy(alpha = 0.26f),
    previewCanvas = Color(0xFF0F1318),
    selection = Color(0xFF526D8D).copy(alpha = 0.24f),
    selectionBorder = Color(0xFF526D8D).copy(alpha = 0.50f),
    folderIcon = Color(0xFF5CA3FA),
    accent = Color(0xFF84BFFF),
)

private val FogColorScheme = lightColorScheme(
    primary = FogPalette.accent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEBFF),
    onPrimaryContainer = Color(0xFF003266),
    secondary = Color(0xFF526D8D),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEAF0F7),
    onSecondaryContainer = Color(0xFF1E324A),
    tertiary = Color(0xFF3171CE),
    onTertiary = Color.White,
    background = FogPalette.content,
    onBackground = Color(0xFF161C24),
    surface = FogPalette.surface,
    onSurface = Color(0xFF161C24),
    surfaceVariant = Color(0xFFEDF1F7),
    onSurfaceVariant = Color(0xFF556070),
    outline = Color(0xFF8C97A8),
    outlineVariant = FogPalette.separator,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = FogPalette.content,
    surfaceContainer = Color(0xFFF2F5F9),
    surfaceContainerHigh = Color(0xFFEAF0F7),
    surfaceContainerHighest = Color(0xFFE1E8F2),
)

private val InkColorScheme = darkColorScheme(
    primary = InkPalette.accent,
    onPrimary = Color(0xFF002D5C),
    primaryContainer = Color(0xFF1F3857),
    onPrimaryContainer = Color(0xFFD6E9FF),
    secondary = Color(0xFF9CB4D4),
    onSecondary = Color(0xFF18293E),
    secondaryContainer = Color(0xFF253242),
    onSecondaryContainer = Color(0xFFDCE6F4),
    tertiary = Color(0xFF5CA3FA),
    onTertiary = Color(0xFF002D5C),
    background = InkPalette.content,
    onBackground = Color(0xFFE8EDF5),
    surface = InkPalette.surface,
    onSurface = Color(0xFFE8EDF5),
    surfaceVariant = Color(0xFF27303C),
    onSurfaceVariant = Color(0xFFA7B3C4),
    outline = Color(0xFF6B778A),
    outlineVariant = InkPalette.separator,
    surfaceContainerLowest = Color(0xFF14181D),
    surfaceContainerLow = InkPalette.content,
    surfaceContainer = InkPalette.surface,
    surfaceContainerHigh = Color(0xFF27303C),
    surfaceContainerHighest = Color(0xFF303B4A),
)

val LanStashShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

private val LanStashTypography = Typography(
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
)

val LocalLanStashPalette = staticCompositionLocalOf { FogPalette }

object LanStashTheme {
    val palette: LanStashPalette
        @Composable get() = LocalLanStashPalette.current
}

@Composable
fun LanStashTheme(
    mode: LanStashAppearanceMode = LanStashAppearanceMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (mode) {
        LanStashAppearanceMode.SYSTEM -> isSystemInDarkTheme()
        LanStashAppearanceMode.FOG -> false
        LanStashAppearanceMode.INK -> true
    }
    val palette = if (darkTheme) InkPalette else FogPalette
    val colorScheme = if (darkTheme) InkColorScheme else FogColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            var ctx = view.context
            while (ctx is ContextWrapper && ctx !is Activity) {
                ctx = ctx.baseContext
            }
            val window = (ctx as? Activity)?.window ?: return@SideEffect
            window.setBackgroundDrawable(ColorDrawable(palette.content.toArgb()))
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }
    CompositionLocalProvider(LocalLanStashPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = LanStashShapes,
            typography = LanStashTypography,
            content = content,
        )
    }
}
