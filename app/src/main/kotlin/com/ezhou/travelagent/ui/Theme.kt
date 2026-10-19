package com.ezhou.travelagent.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.ezhou.travelagent.R

/**
 * The Ethan design system's tokens, mapped once. The values are the token stylesheets of
 * `../ethan_design_system`; the rules a value alone does not carry — density, disclosure,
 * iconography, copy — are that project's `readme.md` and `handoff.md`.
 */
@Immutable
data class Palette(
    val bgApp: Color,
    val bgSunken: Color,
    val card: Color,
    val raised: Color,
    val heading: Color,
    val body: Color,
    val muted: Color,
    val faint: Color,
    val accent: Color,
    val onAccent: Color,
    val textAccent: Color,
    val marker: Color,
    val borderSubtle: Color,
    val borderDefault: Color,
    val borderStrong: Color,
    val rule: Color,
    val wash: Color,
    val successText: Color,
    val warningText: Color,
    val warningSoft: Color,
    val infoText: Color,
    val tintSolid: Color,
    val tintSoft: Color,
    val danger: Color,
    val onDanger: Color,
    val textDanger: Color,
    val scrim: Color,
    val months: List<Pair<Color, Color>>, // soft, solid; tools/badge_hues.py
)

private val Light = Palette(
    bgApp = Color(0xFFF8F6F1),
    bgSunken = Color(0xFFF1EDE5),
    card = Color(0xFFFDFCF9),
    raised = Color(0xFFFDFCF9),
    heading = Color(0xFF211D18),
    body = Color(0xFF3E3830),
    muted = Color(0xFF574F45),
    faint = Color(0xFF70685B),
    accent = Color(0xFFDD7A32),
    onAccent = Color(0xFFFFF8F1),
    textAccent = Color(0xFF944A17),
    marker = Color(0xFFF4D2AC),
    borderSubtle = Color(0xFFE8E2D8),
    borderDefault = Color(0xFFD8D1C5),
    borderStrong = Color(0xFFB5AC9C),
    rule = Color(0x24211D18),
    wash = Color(0x0F211D18),
    successText = Color(0xFF0B6E5D),
    warningText = Color(0xFF8A6403),
    warningSoft = Color(0xFFFDF4CB),
    infoText = Color(0xFF145A76),
    tintSolid = Color(0xFF145A76),
    tintSoft = Color(0xFFDCEDF4),
    danger = Color(0xFF5326FF),
    onDanger = Color(0xFFFDFCFF),
    textDanger = Color(0xFF3A16F5),
    scrim = Color(0x52211D18),
    months = listOf(
        Color(0xFFFFDEDB) to Color(0xFF864A46),
        Color(0xFFF9E6CF) to Color(0xFF7A5523),
        Color(0xFFE4ECD0) to Color(0xFF59642A),
        Color(0xFFD2EFE0) to Color(0xFF276C52),
        Color(0xFFCCEFF6) to Color(0xFF066978),
        Color(0xFFD8E7FF) to Color(0xFF3F5E8C),
        Color(0xFFEFE4FE) to Color(0xFF685183),
    ),
)

private val Dark = Palette(
    bgApp = Color(0xFF15130E),
    bgSunken = Color(0xFF0E0C09),
    card = Color(0xFF2B271F),
    raised = Color(0xFF312D24),
    heading = Color(0xFFF7F4ED),
    body = Color(0xFFD6D0C5),
    muted = Color(0xFFB4AEA2),
    faint = Color(0xFFA59E90),
    accent = Color(0xFFDD7A32),
    onAccent = Color(0xFFFFF8F1),
    textAccent = Color(0xFFF6C08B),
    marker = Color(0xFF5A4837),
    borderSubtle = Color(0xFF3A352C),
    borderDefault = Color(0xFF504A3F),
    borderStrong = Color(0xFF6B6457),
    rule = Color(0x24F7F4ED),
    wash = Color(0x0FF7F4ED),
    successText = Color(0xFF8FE9C4),
    warningText = Color(0xFFFFD98A),
    warningSoft = Color(0xFF3E2D07),
    infoText = Color(0xFF8FD3F0),
    tintSolid = Color(0xFF7FB8D6),
    tintSoft = Color(0xFF2E383F),
    danger = Color(0xFF6A3DFF),
    onDanger = Color(0xFFFFFFFF),
    textDanger = Color(0xFFBCA9FF),
    scrim = Color(0xA8080705),
    months = listOf(
        Color(0xFF3C3130) to Color(0xFFF2A7A0),
        Color(0xFF3A332B) to Color(0xFFE2B47C),
        Color(0xFF33352B) to Color(0xFFB8C683),
        Color(0xFF2C3631) to Color(0xFF84D0AF),
        Color(0xFF2B3638) to Color(0xFF73CDDF),
        Color(0xFF2F343C) to Color(0xFF9AC0F8),
        Color(0xFF36323B) to Color(0xFFCBAFED),
    ),
)

@OptIn(ExperimentalTextApi::class)
private fun variable(resource: Int, weight: FontWeight) =
    Font(resource, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

private val Serif = FontFamily(
    variable(R.font.piazzolla, FontWeight.Normal),
    variable(R.font.piazzolla, FontWeight.SemiBold),
)
private val Sans = FontFamily(
    variable(R.font.instrument_sans, FontWeight.Normal),
    variable(R.font.instrument_sans, FontWeight.Medium),
    variable(R.font.instrument_sans, FontWeight.SemiBold),
)
private val Mono = FontFamily(
    Font(R.font.ibm_plex_mono_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_mono_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_mono_semibold, FontWeight.SemiBold),
)

@Immutable
class Type {
    val screenTitle = TextStyle(fontFamily = Serif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 24.sp, letterSpacing = (-0.009).em)
    val cardTitle = TextStyle(fontFamily = Serif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 20.sp, letterSpacing = (-0.006).em)
    val body = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp)
    val bodyStrong = body.copy(fontWeight = FontWeight.Medium)
    val bodySmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 19.sp)
    val control = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 16.sp)
    val mono = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 19.sp)
    val monoCaption = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)
    val eyebrow = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.075.em)
}

object Radius {
    val chip = 3.dp
    val row = 5.dp
    val control = 7.dp
    val card = 10.dp
    val sheet = 20.dp
}

object Space {
    val gutter = 12.dp
    val card = 12.dp
    val sibling = 8.dp
    val tight = 2.dp
    val touch = 44.dp
}

private val LocalPalette = staticCompositionLocalOf { Light }
private val LocalType = staticCompositionLocalOf { Type() }

object Ink {
    val colors: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current
    val type: Type @Composable @ReadOnlyComposable get() = LocalType.current
}

@Composable
fun InkTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val palette = if (dark) Dark else Light
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = palette.accent,
        onPrimary = palette.onAccent,
        background = palette.bgApp,
        onBackground = palette.body,
        surface = palette.bgApp,
        onSurface = palette.body,
        surfaceVariant = palette.bgSunken,
        onSurfaceVariant = palette.muted,
        outline = palette.borderDefault,
        outlineVariant = palette.borderSubtle,
        error = palette.danger,
        onError = palette.onDanger,
        scrim = palette.scrim,
    )
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
