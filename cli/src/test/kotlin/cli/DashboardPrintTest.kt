package cli

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import ledger.BookingStatus
import ledger.Dashboard
import ledger.Filing
import ledger.MessageOrigin
import ledger.ParsedReservation
import ledger.PlaceDirectory
import ledger.Reservation
import ledger.ReservationType
import ledger.Settings
import ledger.Trip
import ledger.UnreadMail
import ledger.WallTime
import ledger.Ledger
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DashboardPrintTest {

    @Test
    fun `a one way ORD to PDX trip prints MISSING getting back and no identifiers`() {
        val confirmation = "CONF9X7Q"
        val messageId = "msg-SECRET-42"
        val row = Reservation.of(
            ParsedReservation(
                type = ReservationType.FLIGHT,
                bookingStatus = BookingStatus.CONFIRMED,
                title = "WN 3581 ORD→PDX $confirmation",
                provider = "Southwest",
                carrierCode = "WN",
                serviceNumber = "3581",
                confirmation = confirmation,
                start = WallTime.dateTime(LocalDateTime.parse("2026-11-21T08:00")),
                fromName = "Chicago O'Hare (ORD)",
                toName = "Portland (PDX)",
            ),
            MessageOrigin("someone@example.com", messageId, Instant.parse("2026-09-01T00:00:00Z")),
        ).copy(tripId = "trip_fixed", filing = Filing.FILED)
        val ledger = Ledger(
            settings = Settings(homePlaces = listOf("ORD", "MDW", "MKE", "Chicago")),
            trips = listOf(
                Trip(
                    name = "Portland",
                    plannedStart = LocalDate.parse("2026-11-21"),
                    plannedEnd = null,
                    id = "trip_fixed",
                    destination = "Portland",
                ),
            ),
            reservations = listOf(row),
            unread = listOf(
                UnreadMail(
                    messageKey = "someone@example.com|$messageId",
                    subject = "Your confirmation $confirmation",
                    senderDomain = "southwest.com",
                    receivedAt = Instant.parse("2026-09-01T00:00:00Z"),
                    link = "https://mail.google.com/mail/?authuser=someone@example.com#all/$messageId",
                ),
            ),
        )

        val output = Report.dashboard(
            ledger,
            Dashboard.of(ledger, LocalDate.parse("2026-09-30"), PlaceDirectory.airports),
        )

        assertTrue(output.contains("ORD→PDX"), output)
        assertTrue(
            output.lineSequence().any { it.contains("MISSING") && it.contains("getting back") },
            output,
        )
        assertFalse(output.contains(confirmation), output)
        assertFalse(output.contains(row.naturalKeys.single()), output)
        assertFalse(output.contains(messageId), output)
    }

    @Test
    fun `a holiday draft is tagged draft, and a booking proposed to it is too`() {
        val row = Reservation.of(
            ParsedReservation(
                type = ReservationType.FLIGHT,
                bookingStatus = BookingStatus.CONFIRMED,
                title = "UA 1",
                provider = "United",
                carrierCode = "UA",
                serviceNumber = "1",
                start = WallTime.dateTime(LocalDateTime.parse("2026-11-26T09:00")),
                fromName = "Chicago O'Hare (ORD)",
                toName = "Seattle (SEA)",
            ),
            MessageOrigin("someone@example.com", "m1", Instant.parse("2026-09-01T00:00:00Z")),
        )
        val ledger = Ledger(reservations = listOf(row))
        val output = Report.dashboard(
            ledger,
            Dashboard.of(ledger, LocalDate.parse("2026-11-02"), PlaceDirectory.airports),
        )

        assertTrue(output.contains("2026-11-21 → 2026-11-29   Thanksgiving (draft)"), output)
        assertTrue(output.contains("→ Thanksgiving (draft)"), output)
        assertFalse(output.contains("(suggested)"), output)
    }
}
