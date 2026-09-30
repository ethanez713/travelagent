package cli

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import ledger.Ledger
import ledger.MessageOrigin
import ledger.ParsedReservation
import ledger.Reservation
import ledger.ReservationType
import ledger.BookingStatus
import ledger.Settings
import ledger.Trip
import ledger.WallTime
import org.junit.jupiter.api.io.TempDir
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class LedgerFileTest {

    @Test
    fun `a ledger round trips and a second save is the same bytes`(@TempDir dir: Path) {
        val file = LedgerFile(dir.resolve("ledger.json"))
        val row = Reservation.of(
            ParsedReservation(
                type = ReservationType.FLIGHT,
                bookingStatus = BookingStatus.CONFIRMED,
                title = "WN 3581 ORD→PDX",
                provider = "Southwest",
                carrierCode = "WN",
                serviceNumber = "3581",
                confirmation = "CONF9X7Q",
                start = WallTime.dateTime(LocalDateTime.parse("2026-11-21T08:00")),
                fromName = "Chicago O'Hare (ORD)",
                toName = "Portland (PDX)",
            ),
            MessageOrigin("someone@example.com", "m1", Instant.parse("2026-09-01T00:00:00Z")),
        )
        val ledger = Ledger(
            settings = Settings(homePlaces = listOf("ORD", "Chicago")),
            trips = listOf(Trip("Portland", LocalDate.parse("2026-11-21"), null, id = "trip_fixed")),
            reservations = listOf(row),
        )

        file.save(ledger)
        val first = Files.readAllBytes(file.path)
        assertEquals(ledger, file.load())
        file.save(file.load())
        assertContentEquals(first, Files.readAllBytes(file.path))
    }

    @Test
    fun `an absent file is an empty ledger and is not created`(@TempDir dir: Path) {
        val path = dir.resolve("missing").resolve("ledger.json")
        val file = LedgerFile(path)

        assertEquals(Ledger(), file.load())
        assertFalse(Files.exists(path))
    }

    @Test
    fun `the saved file is owner read write only`(@TempDir dir: Path) {
        val file = LedgerFile(dir.resolve("ledger.json"))
        file.save(Ledger(settings = Settings(homePlaces = listOf("ORD"))))

        assertEquals(
            PosixFilePermissions.fromString("rw-------"),
            Files.getPosixFilePermissions(file.path),
        )
    }
}
