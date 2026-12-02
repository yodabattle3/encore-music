package com.encore.music.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.encore.music.data.AppSettings
import com.encore.music.data.ThemeMode

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFF5C86),
    onPrimary = Color(0xFF3A0016),
    primaryContainer = Color(0xFF5C1230),
    onPrimaryContainer = Color(0xFFFFD9E0),
    secondary = Color(0xFFFFB86B),
    onSecondary = Color(0xFF3D2200),
    secondaryContainer = Color(0xFF4F3110),
    onSecondaryContainer = Color(0xFFFFDDB8),
    tertiary = Color(0xFF8CC8FF),
    onTertiary = Color(0xFF00325A),
    background = Color(0xFF0B0910),
    onBackground = Color(0xFFEDE6EE),
    surface = Color(0xFF0B0910),
    onSurface = Color(0xFFEDE6EE),
    surfaceVariant = Color(0xFF2A2430),
    onSurfaceVariant = Color(0xFFCFC3D0),
    surfaceContainerLowest = Color(0xFF07060A),
    surfaceContainerLow = Color(0xFF131019),
    surfaceContainer = Color(0xFF19151F),
    surfaceContainerHigh = Color(0xFF221C29),
    surfaceContainerHighest = Color(0xFF2C2534),
    outline = Color(0xFF988E9A),
    outlineVariant = Color(0xFF4A424E),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFFC2185B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD9E2),
    onPrimaryContainer = Color(0xFF3E0019),
    secondary = Color(0xFF8F4F00),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDCBE),
    onSecondaryContainer = Color(0xFF2E1500),
    tertiary = Color(0xFF00629E),
    onTertiary = Color.White,
    background = Color(0xFFFFF8F8),
    onBackground = Color(0xFF201A1C),
    surface = Color(0xFFFFF8F8),
    onSurface = Color(0xFF201A1C),
    surfaceVariant = Color(0xFFF2DDE1),
    onSurfaceVariant = Color(0xFF514347),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFCF0F2),
    surfaceContainer = Color(0xFFF7EAEC),
    surfaceContainerHigh = Color(0xFFF1E4E6),
    surfaceContainerHighest = Color(0xFFEBDFE1),
    outline = Color(0xFF837377),
    outlineVariant = Color(0xFFD5C2C6),
)

private fun ColorScheme.pureBlack() = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0A0A0A),
    surfaceContainer = Color(0xFF111111),
    surfaceContainerHigh = Color(0xFF181818),
    surfaceContainerHighest = Color(0xFF222222),
)

private val BaseType = Typography()
private val AppType = Typography(
    displayLarge = BaseType.displayLarge.copy(fontWeight = FontWeight.Black, letterSpacing = (-1.5).sp),
    displayMedium = BaseType.displayMedium.copy(fontWeight = FontWeight.Black, letterSpacing = (-1).sp),
    displaySmall = BaseType.displaySmall.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
    headlineLarge = BaseType.headlineLarge.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
    headlineMedium = BaseType.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp),
    headlineSmall = BaseType.headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    titleLarge = BaseType.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleMedium = BaseType.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelSmall = BaseType.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** Encore's signature pink → orange → violet sweep, used for highlights. */
val BrandGradient = listOf(Color(0xFFFF4F7B), Color(0xFFFF9A5A), Color(0xFF9B6BFF))

fun isDark(settings: AppSettings, systemDark: Boolean) = when (settings.theme) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK, ThemeMode.BLACK -> true
}

@Composable
fun EncoreTheme(settings: AppSettings, content: @Composable () -> Unit) {
    val dark = isDark(settings, isSystemInDarkTheme())
    val context = LocalContext.current
    var scheme = when {
        settings.dynamicColor && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkColors
        else -> LightColors
    }
    if (settings.theme == ThemeMode.BLACK) scheme = scheme.pureBlack()
    MaterialTheme(colorScheme = scheme, typography = AppType, shapes = AppShapes, content = content)
}
