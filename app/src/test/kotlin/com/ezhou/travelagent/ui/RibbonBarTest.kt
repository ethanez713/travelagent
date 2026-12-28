package com.ezhou.travelagent.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import ledger.ReservationType
import ledger.RibbonPiece
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RibbonBarTest {
    private val ride = RibbonPiece.Ride(ReservationType.FLIGHT, emptyList())

    private fun stay(nights: Int, city: String = "Porto") =
        RibbonPiece.Nights(List(nights) { LocalDate.of(2027, 3, 1).plusDays(it.toLong()) }, city, stay = null, note = null)

    private fun List<Dp>.total() = fold(0.dp) { sum, width -> sum + width } + 2.dp * (size - 1)

    @Test fun `rides keep their tile and nights share the rest by length`() {
        val widths = ribbonWidths(listOf(ride, stay(1), ride, stay(4), ride), 380.dp, 24.dp)
        assertEquals(listOf(24.dp, 24.dp, 24.dp), widths.filterIndexed { index, _ -> index % 2 == 0 })
        assertTrue(widths[3] > widths[1] * 2)
        assertEquals(380f, widths.total().value, 0.1f)
    }

    @Test fun `a trip with more pieces than room still fits`() {
        val crowded = List(41) { if (it % 2 == 0) ride else stay(1) }
        val widths = ribbonWidths(crowded, 340.dp, 24.dp)
        assertTrue(widths.all { it > 0.dp })
        assertEquals(340f, widths.total().value, 0.1f)
        assertEquals(340f, ribbonWidths(listOf(ride, ride), 340.dp, 24.dp).total().value, 0.1f)
    }

    @Test fun `neighbouring cities differ, and a city returned to keeps its colour`() {
        val palette = listOf(Color.Red, Color.Green, Color.Blue)
        val tones = cityTones(listOf(stay(1, "Lisbon"), stay(1, "Porto"), stay(1, "Faro"), stay(1, "Lisbon")), palette)
        assertEquals(3, tones.size)
        assertEquals(palette.toSet(), tones.values.toSet())
    }
}
