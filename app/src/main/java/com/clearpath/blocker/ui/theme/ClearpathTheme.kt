package com.clearpath.blocker.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.clearpath.blocker.R

@Immutable
data class ClearpathColors(
    val bg: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val text: Color,
    val textSecondary: Color,
    val primary: Color,
    val primaryPressed: Color,
    val onPrimary: Color,
    val gate: Color,
    val onGate: Color,
    val control: Color,
    val divider: Color,
    val destructive: Color,
)

private val LightColors = with(DesignTokens.Light) {
    ClearpathColors(
        Color(BG), Color(SURFACE), Color(SURFACE_HIGH), Color(TEXT), Color(TEXT_SECONDARY),
        Color(PRIMARY), Color(PRIMARY_PRESSED), Color(ON_PRIMARY), Color(GATE), Color(ON_GATE),
        Color(CONTROL), Color(DIVIDER), Color(DESTRUCTIVE),
    )
}

private val DarkColors = with(DesignTokens.Dark) {
    ClearpathColors(
        Color(BG), Color(SURFACE), Color(SURFACE_HIGH), Color(TEXT), Color(TEXT_SECONDARY),
        Color(PRIMARY), Color(PRIMARY_PRESSED), Color(ON_PRIMARY), Color(GATE), Color(ON_GATE),
        Color(CONTROL), Color(DIVIDER), Color(DESTRUCTIVE),
    )
}

/** Archivo's default instance is weight 600, so every style must set both axes explicitly. */
@OptIn(ExperimentalTextApi::class)
private fun archivo(weight: Int, width: Float) = FontFamily(
    Font(
        resId = R.font.archivo,
        weight = FontWeight(weight),
        variationSettings = FontVariation.Settings(
            FontVariation.weight(weight),
            FontVariation.width(width),
        ),
    ),
)

private fun style(size: Int, line: Int, weight: Int, width: Float, tracking: Float, tabular: Boolean = false) =
    TextStyle(
        fontFamily = archivo(weight, width),
        fontWeight = FontWeight(weight),
        fontSize = size.sp,
        lineHeight = line.sp,
        letterSpacing = tracking.em,
        fontFeatureSettings = if (tabular) "tnum" else null,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    )

object ClearpathType {
    val status = style(36, 40, 680, 112f, -0.02f)
    val timer = style(56, 60, 680, 112f, -0.02f, tabular = true)
    val sheetTitle = style(24, 32, 680, 112f, -0.02f)
    val heading = style(20, 26, 650, 112f, -0.01f)
    val wordmark = style(16, 20, 650, 112f, 0f)
    val title = style(17, 22, 600, 100f, 0f)
    val field = style(17, 22, 450, 100f, 0f)
    val body = style(15, 22, 450, 100f, 0f, tabular = true)
    val bodyStrong = style(15, 22, 600, 100f, 0f)
    val meta = style(14, 20, 450, 100f, 0.005f, tabular = true)
    val state = style(14, 20, 600, 100f, 0.005f)
}

object Easings {
    private fun of(v: FloatArray) = CubicBezierEasing(v[0], v[1], v[2], v[3])
    val move = of(DesignTokens.Motion.MOVE)
    val enter = of(DesignTokens.Motion.ENTER)
    val exit = of(DesignTokens.Motion.EXIT)
}

private val LocalColors = staticCompositionLocalOf { LightColors }

object Clearpath {
    val colors: ClearpathColors
        @Composable get() = LocalColors.current
    val type = ClearpathType
}

@Composable
fun ClearpathTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val c = if (dark) DarkColors else LightColors
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = c.primary, onPrimary = c.onPrimary, background = c.bg, onBackground = c.text,
        surface = c.surface, onSurface = c.text, surfaceVariant = c.surfaceHigh,
        onSurfaceVariant = c.textSecondary, error = c.destructive, outline = c.control,
        outlineVariant = c.divider,
    )
    val square = RoundedCornerShape(0.dp)
    CompositionLocalProvider(LocalColors provides c) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = Shapes(square, square, square, square, square),
            content = content,
        )
    }
}
