package com.ezhou.travelagent.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ezhou.travelagent.R

/** Every colour the app draws with. `PaletteTest` holds each text colour to 4.5:1 on what it sits on. */
@Immutable
data class Palette(
    val background: Color,
    /** Cards, sheets and the tab bar. */
    val surface: Color,
    /** Secondary buttons and chips, on either of the above. */
    val control: Color,
    val line: Color,
    val text: Color,
    val muted: Color,
    /** Chevrons, pencils and handles: shapes, never words. */
    val faint: Color,
    val primary: Color,
    val onPrimary: Color,
    val link: Color,
    val ok: Color,
    val gap: Color,
    val soon: Color,
    /** The tile a leg sits in on a ribbon; its icon is [onTile]. */
    val leg: Color,
) {
    val badge = Color(0xFFD43D2A)
    val scrim = Color(0x99040A10)
    val onTile = Color.White

    /** Cities on a ribbon, in the order a trip meets them. */
    val cities = listOf(Color(0xFF0A5C8C), Color(0xFF0E7A6B), Color(0xFF8A4B2B), Color(0xFF6B4E9B))
}

/** The head of a trip is the same blue in both themes. */
object TripHead {
    val background = Color(0xFF0A3A58)
    val text = Color.White
    val muted = Color(0xFFD3E9F5)
    val gap = Color(0xFFFFD9D1)
    val leg = Color(0xFF2C4258)
    /** Stands in for the city blue, which would sink into [background]. */
    val blueCity = Color(0xFF062C46)
}

internal val LightPalette = Palette(
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFEEF3F7),
    control = Color(0xFFE1E9F0),
    line = Color(0xFFD5DEE6),
    text = Color(0xFF0D1B2A),
    muted = Color(0xFF54636F),
    faint = Color(0xFF64727F),
    primary = Color(0xFF0D1B2A),
    onPrimary = Color(0xFFFFFFFF),
    link = Color(0xFF0A5C8C),
    ok = Color(0xFF1F6B52),
    gap = Color(0xFFC23322),
    soon = Color(0xFF8A5B00),
    leg = Color(0xFF0D1B2A),
)

internal val DarkPalette = Palette(
    background = Color(0xFF0B1622),
    surface = Color(0xFF132233),
    control = Color(0xFF1C2F43),
    line = Color(0xFF25394E),
    text = Color(0xFFF1F6FA),
    muted = Color(0xFFA3B4C4),
    faint = Color(0xFF8599AB),
    primary = Color(0xFFF1F6FA),
    onPrimary = Color(0xFF0D1B2A),
    link = Color(0xFF8CCBEE),
    ok = Color(0xFF6FD0A5),
    gap = Color(0xFFFF8A78),
    soon = Color(0xFFFFC94D),
    leg = Color(0xFF2C4258),
)

/**
 * Compose loads every font through one Paint, which ignores a variation equal to its last and so leaves
 * the second of two families asked for the same weight at its file's default. [nudge] keeps them apart.
 */
@OptIn(ExperimentalTextApi::class)
private fun variable(resource: Int, weight: FontWeight, nudge: Int = 0, vararg axes: FontVariation.Setting) =
    Font(resource, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight + nudge), *axes))

/** Left alone the file gives its display cut, whose spaces are too thin to part words at title sizes. */
private val Piazzolla = FontFamily(
    variable(R.font.piazzolla, FontWeight.SemiBold, nudge = 1, FontVariation.Setting("opsz", TITLE_CUT)),
)
private val Hanken = FontFamily(
    variable(R.font.hanken_grotesk, FontWeight.Normal),
    variable(R.font.hanken_grotesk, FontWeight.Medium),
    variable(R.font.hanken_grotesk, FontWeight.SemiBold),
    variable(R.font.hanken_grotesk, FontWeight.Bold),
)

private const val TITLE_CUT = 14f

private fun heading(size: Int, line: Int) =
    TextStyle(fontFamily = Piazzolla, fontWeight = FontWeight.SemiBold, fontSize = size.sp, lineHeight = line.sp)

private fun text(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Hanken, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, fontFeatureSettings = "tnum")

/** For the parts Material draws itself: the date and time pickers. */
private val MaterialType = Typography().run {
    copy(
        displayLarge = displayLarge.copy(fontFamily = Hanken),
        bodyLarge = bodyLarge.copy(fontFamily = Hanken),
        labelLarge = labelLarge.copy(fontFamily = Hanken),
        titleSmall = titleSmall.copy(fontFamily = Hanken),
        bodySmall = bodySmall.copy(fontFamily = Hanken),
    )
}

/** Titles, trips and months are Piazzolla. Rows, labels and figures are Hanken Grotesk, whose figures are all one width. */
object Type {
    val title = heading(20, 24)
    val day = text(17, 20, FontWeight.Bold)
    val card = heading(17, 20)
    val month = heading(16, 19)
    val cardSmall = heading(14, 18)

    val row = text(14, 18, FontWeight.SemiBold)
    val rowSmall = text(13, 16, FontWeight.SemiBold)
    val body = text(14, 18)
    val value = text(14, 18, FontWeight.Medium)
    val button = text(13, 16, FontWeight.SemiBold)
    val meta = text(12, 16)
    val metaStrong = text(12, 16, FontWeight.SemiBold)
    val section = text(12, 16, FontWeight.Bold)
    val tiny = text(11, 14)
    val tinyStrong = text(11, 14, FontWeight.SemiBold)
    val tag = text(10, 14, FontWeight.Bold)
}

object Radius {
    val bar = 4.dp
    val around = 6.dp
    val control = 8.dp
    val strip = 10.dp
    val card = 12.dp
    val sheet = 20.dp
}

object Space {
    val side = 14.dp
    val touch = 40.dp
}

private val LocalPalette = staticCompositionLocalOf { LightPalette }

val Colors: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val palette = if (dark) DarkPalette else LightPalette
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = palette.primary,
        onPrimary = palette.onPrimary,
        background = palette.background,
        onBackground = palette.text,
        surface = palette.background,
        onSurface = palette.text,
        surfaceVariant = palette.surface,
        onSurfaceVariant = palette.muted,
        outline = palette.line,
        outlineVariant = palette.line,
        error = palette.gap,
        onError = palette.onPrimary,
        scrim = palette.scrim,
    )
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, typography = MaterialType) {
            CompositionLocalProvider(LocalTextStyle provides Type.body.copy(color = palette.text), content = content)
        }
    }
}
