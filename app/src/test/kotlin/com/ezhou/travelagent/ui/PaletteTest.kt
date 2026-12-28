package com.ezhou.travelagent.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class PaletteTest {
    private fun contrast(a: Color, b: Color): Float {
        val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private fun assertReadable(what: String, ink: Color, ground: Color, least: Float = 4.5f) {
        val ratio = contrast(ink, ground)
        assertTrue("$what is $ratio:1", ratio >= least)
    }

    @Test fun `every text colour is readable on everything it is written on`() {
        for ((theme, palette) in listOf("light" to LightPalette, "dark" to DarkPalette)) with(palette) {
            for ((name, ink) in listOf("text" to text, "muted" to muted, "link" to link, "ok" to ok, "gap" to gap, "soon" to soon)) {
                assertReadable("$theme $name on background", ink, background)
                assertReadable("$theme $name on surface", ink, surface)
            }
            assertReadable("$theme button", text, control)
            assertReadable("$theme danger button", gap, control)
            assertReadable("$theme muted on a past trip", muted, control)
            assertReadable("$theme primary button", onPrimary, primary)
            assertReadable("$theme badge", onTile, badge)
            assertReadable("$theme leg", onTile, leg)
            cities.forEach { assertReadable("$theme city", onTile, it) }
            assertReadable("$theme shapes", faint, surface, least = 3f)
        }
    }

    @Test fun `the head of a trip is readable in both themes`() {
        for (ink in listOf(TripHead.text, TripHead.muted, TripHead.gap)) assertReadable("trip head", ink, TripHead.background)
        assertReadable("trip head city", TripHead.text, TripHead.blueCity)
    }
}
