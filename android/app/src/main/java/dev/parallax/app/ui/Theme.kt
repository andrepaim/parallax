package dev.parallax.app.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import dev.parallax.app.ArticleTypeface
import dev.parallax.app.LineSpacing
import dev.parallax.app.R
import dev.parallax.app.ReaderSettings

// Static Latin subsets shared with Libretto and DistillPod. OFL licenses are in assets/licenses.
internal val Inter = FontFamily(
    Font(R.font.inter_regular),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold)
)
internal val Newsreader = FontFamily(
    Font(R.font.newsreader_regular),
    Font(R.font.newsreader_medium, FontWeight.Medium)
)

private fun uiType(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = Inter, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
)

private val type = Typography(
    headlineLarge = uiType(32, 36, FontWeight.Medium).copy(fontFamily = Newsreader, letterSpacing = (-0.85).sp),
    titleLarge = uiType(20, 26, FontWeight.SemiBold),
    titleMedium = uiType(16, 22, FontWeight.SemiBold),
    titleSmall = uiType(15, 20, FontWeight.SemiBold),
    bodyLarge = uiType(15, 22),
    bodyMedium = uiType(14, 20),
    bodySmall = uiType(13, 18),
    labelLarge = uiType(14, 20, FontWeight.SemiBold),
    labelMedium = uiType(13, 18, FontWeight.Medium),
    labelSmall = uiType(13, 18)
)

private fun ReaderSettings.articleStyle(): TextStyle {
    val height = when (lineSpacing) {
        LineSpacing.COMPACT -> if (largeText) 31 else 26
        LineSpacing.REGULAR -> if (largeText) 35 else 30
        LineSpacing.RELAXED -> if (largeText) 41 else 35
    }
    return uiType(if (largeText) 24 else 20, height).copy(
        fontFamily = if (typeface == ArticleTypeface.SERIF) Newsreader else Inter
    )
}

internal val LocalArticleStyle = staticCompositionLocalOf { ReaderSettings().articleStyle() }

internal data class Palette(
    val paper: Color, val reading: Color, val sheet: Color, val secondary: Color,
    val ink: Color, val readingText: Color, val detail: Color, val line: Color,
    val blue: Color, val onBlue: Color, val wash: Color, val warm: Color, val scrim: Color
)

private val light = Palette(
    paper = Color(0xFFFAF6EE), reading = Color(0xFFFBF7EF), sheet = Color(0xFFF3EEE4), secondary = Color(0xFFEDE6D9),
    ink = Color(0xFF1D1915), readingText = Color(0xFF211D18), detail = Color(0xFF665D52), line = Color(0xFFD8CEBE),
    blue = Color(0xFF2D55A0), onBlue = Color.White, wash = Color(0xFFDCE5F7),
    warm = Color(0xFF894B17), scrim = Color(0x6B1D1915)
)
private val dark = Palette(
    paper = Color(0xFF12110F), reading = Color(0xFF12110F), sheet = Color(0xFF1B1A17), secondary = Color(0xFF24221F),
    ink = Color(0xFFF1ECE4), readingText = Color(0xFFE4DED3), detail = Color(0xFFADA597), line = Color(0xFF38342F),
    blue = Color(0xFF9DB8F2), onBlue = Color(0xFF0D1F44), wash = Color(0xFF22324F),
    warm = Color(0xFFFFC588), scrim = Color(0x99000000)
)

internal val LocalPalette = staticCompositionLocalOf { light }

// Keep Material controls on the same surfaces and selection colors as the reading column.
private fun Palette.scheme(base: ColorScheme) = base.copy(
    primary = blue, onPrimary = onBlue, primaryContainer = wash, onPrimaryContainer = blue,
    secondary = blue, onSecondary = onBlue, secondaryContainer = wash, onSecondaryContainer = blue,
    tertiary = blue, onTertiary = onBlue, tertiaryContainer = wash, onTertiaryContainer = blue,
    background = paper, onBackground = ink, surface = paper, onSurface = ink, surfaceTint = blue,
    surfaceVariant = secondary, onSurfaceVariant = detail, surfaceBright = sheet, surfaceDim = paper,
    surfaceContainerLowest = paper, surfaceContainerLow = sheet, surfaceContainer = sheet,
    surfaceContainerHigh = secondary, surfaceContainerHighest = secondary,
    outline = detail, outlineVariant = line, scrim = scrim
)

private val lightScheme = light.scheme(lightColorScheme())
private val darkScheme = dark.scheme(darkColorScheme())

@Composable
internal fun ParallaxTheme(settings: ReaderSettings = ReaderSettings(), content: @Composable () -> Unit) {
    val night = settings.appearance.isDark(isSystemInDarkTheme())
    SystemBarIcons(night)
    CompositionLocalProvider(
        LocalPalette provides if (night) dark else light,
        LocalArticleStyle provides settings.articleStyle()
    ) {
        MaterialTheme(colorScheme = if (night) darkScheme else lightScheme, typography = type, content = content)
    }
}

@Composable
private fun SystemBarIcons(night: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    SideEffect {
        val bars = WindowCompat.getInsetsController(window, view)
        bars.isAppearanceLightStatusBars = !night
        bars.isAppearanceLightNavigationBars = !night
    }
}
