package ledger

import kotlin.test.Test
import kotlin.test.assertEquals

class TripDaysTest {

    private fun DayRow.text(): String = when (this) {
        is DayRow.Booking -> reservation.name(chicagoCities) + if (pending) " +" else ""
        is DayRow.NoBed -> "no bed after ${before?.name(chicagoCities)} before ${after?.service}"
        is DayRow.NoRide -> "no ${item.shortLabel}"
        is DayRow.Break -> text
    }

    private fun TripView.text() = days().associate { it.date?.toString() to it.rows.map { row -> row.text() } }

    @Test
    fun `a day holds its legs, stays and holes by the clock`() {
        assertEquals(
            mapOf<String?, List<String>>(
                "2026-11-02" to listOf("TP 218, ORD to LIS"),
                "2026-11-03" to listOf("Miradouro"),
                "2026-11-05" to listOf("Rail 125, Lisbon to Porto", "Ribeira Rooms"),
                "2026-11-07" to listOf("no bed after Ribeira Rooms before TP 215"),
                "2026-11-08" to listOf("TP 215, OPO to ORD"),
            ),
            iberia().text(),
        )
    }

    @Test
    fun `a missing way there opens the trip, a missing way back closes it, and undated bookings come last`() {
        val view = tripView(
            Trip("Coast", java.time.LocalDate.parse("2026-11-02"), java.time.LocalDate.parse("2026-11-03")),
            hotel("Alder Inn", "Seattle", "2026-11-02", "2026-11-03"),
            car().copy(start = null, end = null),
        )
        assertEquals(
            listOf<Pair<String?, List<String>>>("2026-11-02" to listOf("no There", "Alder Inn"), "2026-11-03" to listOf("no Back"), null to listOf("Avis, SEA")),
            view.text().toList(),
        )
    }

    @Test
    fun `a proposed booking sits on its day, and a cancelled one is set aside`() {
        val trip = Trip("2026-11 Iberia")
        val filed = ledgerWith(trip, *IBERIA, hotel("Old Inn", "Porto", "2026-11-05", "2026-11-07").copy(bookingStatus = BookingStatus.CANCELLED))
        val ledger = filed.copy(reservations = filed.reservations + reservation(hotel("Hotel Douro", "Porto", "2026-11-07", "2026-11-08")))
        val view = dashboardOf(ledger).upcoming.single()
        assertEquals(listOf("Hotel Douro +", "no bed after Ribeira Rooms before TP 215"), view.text()["2026-11-07"])
        assertEquals(listOf("Old Inn"), view.setAside.map { it.name(chicagoCities) })
    }
}
