package cli

import kotlinx.coroutines.runBlocking
import ledger.Ingest
import ledger.Trip
import ledger.TripAttachment
import scan.FakeMail
import scan.Scanner
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReportTest {

    private val tokyo = Trip("2026-11 Tokyo", LocalDate.parse("2026-11-03"), LocalDate.parse("2026-11-14"))
    private val today = LocalDate.parse("2026-09-15")

    private fun ledgerReport(vararg fixtures: String, trips: List<Trip> = listOf(tokyo)): String {
        val summary = runBlocking {
            Scanner(FakeMail.ofFixtures(*fixtures)).scan("me@example.com", "q", maxMessages = 100)
        }
        val reservations = TripAttachment.attach(Ingest.run(emptyList(), summary.reservations).reservations, trips)
        return Report.ledger(trips, reservations, summary.unreadable, today, includePast = false)
    }

    @Test
    fun `a complete trip reports both checks satisfied with the evidence that satisfied them`() {
        val report = ledgerReport("united-flight-jsonld.eml")
        assertTrue(report.contains("outbound travel"), report)
        assertTrue(report.contains("SATISFIED"), report)
        assertTrue(report.contains("UA 881 SFO→NRT"), report)
        assertTrue(report.contains("UA 882 NRT→SFO"), report)
    }

    @Test
    fun `a cancelled outbound reads MISSING and names the cancelled row rather than hiding it`() {
        val report = ledgerReport("united-flight-jsonld.eml", "united-flight-cancelled.eml")
        assertTrue(report.contains("MISSING"), report)
        assertTrue(report.contains("cancelled reservation(s) attached here were ignored"), report)
    }

    @Test
    fun `unreadable mail is reported ledger-wide and said to be ledger-wide`() {
        val report = ledgerReport("united-flight-jsonld.eml", "marketing-no-markup.eml")
        assertTrue(report.contains("1 message(s) looked like travel and could not be read"), report)
        assertTrue(report.contains("rather than per trip"), report)
    }

    @Test
    fun `every report says what it did not check`() {
        val report = ledgerReport("united-flight-jsonld.eml")
        assertTrue(report.contains("It did not check:"), report)
        assertTrue(report.contains("goes to or from the trip's destination"), report)
        assertTrue(report.contains("multi-city"), report)
    }

    @Test
    fun `a reservation overlapping no trip is surfaced, not swallowed`() {
        val elsewhere = Trip("2027-02 Nowhere", LocalDate.parse("2027-02-01"), LocalDate.parse("2027-02-05"))
        val report = ledgerReport("united-flight-jsonld.eml", trips = listOf(elsewhere))
        assertTrue(report.contains("overlap no trip's dates"), report)
    }

    @Test
    fun `an empty Trips tab says what to type rather than reporting nothing`() {
        val report = Report.ledger(emptyList(), emptyList(), 0, today, includePast = false)
        assertTrue(report.contains("Add a row to the Trips tab"), report)
    }

    @Test
    fun `a trip that has already ended is hidden unless asked for`() {
        val past = Trip("2026-01 Past", LocalDate.parse("2026-01-01"), LocalDate.parse("2026-01-08"))
        val hidden = Report.ledger(listOf(past), emptyList(), 0, today, includePast = false)
        val shown = Report.ledger(listOf(past), emptyList(), 0, today, includePast = true)

        assertTrue(hidden.contains("pass --all"), hidden)
        assertFalse(hidden.contains("outbound travel"), hidden)
        assertTrue(shown.contains("outbound travel"), shown)
    }

    /**
     * The documented first run scans before any trip exists, so every row is written with an
     * empty `trip_name`. Reporting off that stored value reports an empty trip forever.
     */
    @Test
    fun `a trip added after the scan picks up the reservations already in the sheet`() {
        val scanned = ledger.Reservation.of(
            ledger.ParsedReservation(
                type = ledger.ReservationType.FLIGHT,
                bookingStatus = ledger.BookingStatus.CONFIRMED,
                title = "AA 1 SFO→JFK",
                carrierCode = "AA",
                serviceNumber = "1",
                confirmation = "Q1",
                start = ledger.WallTime.parse("2026-11-03T11:20"),
            ),
            ledger.MessageOrigin("me@example.com", "m1", java.time.Instant.parse("2026-09-01T00:00:00Z")),
        )
        val asStoredInTheSheet = ledger.ReservationsTab.read(
            listOf(ledger.ReservationsTab.headers, ledger.ReservationsTab.toRow(scanned))
        )
        assertEquals(null, asStoredInTheSheet.single().tripName)

        val trips = listOf(tokyo)
        val report = Report.ledger(
            trips, TripAttachment.attach(asStoredInTheSheet, trips), null, today, includePast = true,
        )

        assertTrue(report.contains("SATISFIED"), report)
        assertFalse(report.contains("overlap no trip"), report)
    }

    @Test
    fun `the scan summary explains why mail yielded nothing instead of only counting it`() {
        val summary = runBlocking {
            Scanner(FakeMail.ofFixtures("marketing-no-markup.eml")).scan("me@example.com", "q", 10)
        }
        val report = Report.scan(summary)
        assertTrue(report.contains("L1 reads vendor markup only"), report)
    }

    @Test
    fun `the report says loudly that a rule has broken`() {
        val summary = runBlocking {
            Scanner(FakeMail.ofFixtures("rail-amtrak-format-changed.eml")).scan("me@x.test", "q", 10)
        }
        val report = Report.scan(summary)
        assertTrue(report.contains("recognised and could not be read"), report)
        assertTrue(report.contains("Amtrak"), report)
    }
}
