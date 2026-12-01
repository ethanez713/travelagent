package ledger

import java.time.Instant
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LedgerCodecTest {
    @Test
    fun `a trip's draft flag survives a round trip and is false in a ledger without it`() {
        val ledger = Actions.createTrip(Ledger(), "Maybe", draft = true)
        val text = LedgerCodec.encode(ledger)

        assertEquals(ledger, LedgerCodec.decode(text))
        val without = text.replace(Regex(""",\s*"draft": true"""), "")
        assertEquals(false, LedgerCodec.decode(without).trips.single().draft)
    }

    @Test
    fun `a ledger with every field populated round trips equal`() {
        val planned = trip(name = "Portland", start = "2026-11-21", end = "2026-11-29").copy(
            id = "trip_fixed",
            destination = "Portland",
            notes = "train week",
            marks = mapOf(ChecklistItem.GETTING_AROUND to Mark(Mark.Kind.NOT_NEEDED, "walking")),
            customItems = listOf(CustomItem("c1", "passport", done = true)),
            holiday = "thanksgiving:2026",
        )
        val row = reservation(
            flight().copy(
                end = WallTime.dateTime(LocalDateTime.parse("2026-11-04T15:00"), "Asia/Tokyo"),
                travelers = listOf("Jane"),
                externalId = "uid-1",
                parseConfidence = ParseConfidence.REVIEW,
            ),
            "m1",
            "2026-09-01T00:00:00Z",
        ).copy(
            tripId = planned.id,
            filing = Filing.FILED,
            edits = mapOf(EditableField.TITLE to "Hello", EditableField.CONFIRMATION to "ZZZ"),
        )
        val ledger = Ledger(
            settings = Settings(
                homePlaces = listOf("Chicago", "ORD"),
                regions = listOf(Region("Pacific Northwest", listOf("SEA", "PDX"))),
                holidays = listOf(
                    Holiday.builtIns.single { it.id == "thanksgiving" }.copy(destination = "Portland"),
                    Holiday("holiday_fixed", "Leap", HolidayDate.Fixed(2, 29), on = false, weekendSide = WeekendSide.AFTER),
                    Holiday("holiday_lunar", "Dragon Boat", HolidayDate.Lunar(5, 5), destination = "Taipei"),
                    Holiday("holiday_last", "Last Monday", HolidayDate.NthWeekday(5, 1, -1)),
                ),
            ),
            trips = listOf(planned),
            reservations = listOf(row),
            unread = listOf(
                UnreadMail(
                    messageKey = "someone@example.com|m9",
                    subject = "Check in",
                    senderDomain = "united.com",
                    receivedAt = Instant.parse("2026-09-02T03:04:05Z"),
                    link = "https://mail.google.com/mail/?authuser=someone@example.com#all/m9",
                    state = UnreadMail.State.DISMISSED,
                ),
            ),
            ignoredSenders = setOf("spam.example"),
            keptApart = setOf(keptApartKey(row.reservationId, "reservation_other")),
            skippedHolidays = setOf("mid-autumn:2026", "christmas:2025"),
        )

        val encoded = LedgerCodec.encode(ledger)
        assertTrue(encoded.contains("\"type\": \"fixed\""))
        assertTrue(encoded.contains("\"type\": \"weekday\""))
        assertTrue(encoded.contains("\"type\": \"lunar\""))
        assertTrue(encoded.contains("\"weekday\": 4"))
        assertEquals(ledger, LedgerCodec.decode(encoded))
    }

    @Test
    fun `json with an unknown key decodes`() {
        val encoded = LedgerCodec.encode(Ledger(settings = Settings(homePlaces = listOf("Chicago"))))
        val withUnknown = encoded.replaceFirst("{", "{\n  \"future\": true,")
        assertEquals(
            Ledger(settings = Settings(homePlaces = listOf("Chicago"))),
            LedgerCodec.decode(withUnknown),
        )
    }

    @Test
    fun `a ledger saved before sheet export still loads`() {
        val saved = Ledger(settings = Settings(homePlaces = listOf("ORD"), exportSheetId = "sheet_1"))
        assertEquals("sheet_1", LedgerCodec.decode(LedgerCodec.encode(saved)).settings.exportSheetId)

        val without = LedgerCodec.encode(Ledger(settings = Settings(homePlaces = listOf("ORD"))))
            .replace(Regex(""",\s*"exportSheetId"\s*:\s*null"""), "")
        assertFalse(without.contains("exportSheetId"))
        val decoded = LedgerCodec.decode(without)
        assertEquals(null, decoded.settings.exportSheetId)
        assertEquals(listOf("ORD"), decoded.settings.homePlaces)
    }

    @Test
    fun `a ledger saved before place aliases still loads`() {
        val saved = Ledger(settings = Settings(
            homePlaces = listOf("ORD"),
            placeAliases = listOf(PlaceAlias("Lisboa", "Lisbon")),
        ))
        assertEquals(
            listOf(PlaceAlias("Lisboa", "Lisbon")),
            LedgerCodec.decode(LedgerCodec.encode(saved)).settings.placeAliases,
        )

        val without = LedgerCodec.encode(Ledger(settings = Settings(homePlaces = listOf("ORD"))))
            .replace(Regex(""",\s*"placeAliases"\s*:\s*\[\s*]"""), "")
        assertFalse(without.contains("placeAliases"))
        val decoded = LedgerCodec.decode(without)
        assertEquals(emptyList(), decoded.settings.placeAliases)
        assertEquals(listOf("ORD"), decoded.settings.homePlaces)
    }

    @Test
    fun `a ledger saved before holidays loads the built ins on`() {
        val encoded = LedgerCodec.encode(
            Ledger(
                settings = Settings(homePlaces = listOf("ORD")),
                trips = listOf(trip(name = "Tokyo").copy(id = "trip_fixed")),
            ),
        )
        val legacy = encoded
            .replace(Regex(""",\s*"holidays"\s*:\s*\[[\s\S]*?]"""), "")
            .replace(Regex(""",\s*"skippedHolidays"\s*:\s*\[[\s\S]*?]"""), "")
            .replace(Regex(""",\s*"holiday"\s*:\s*null"""), "")
        assertFalse(legacy.contains("\"holidays\""))
        assertFalse(legacy.contains("\"skippedHolidays\""))
        assertFalse(legacy.contains("\"holiday\""))

        val decoded = LedgerCodec.decode(legacy)
        assertEquals(Holiday.builtIns, decoded.settings.holidays)
        assertTrue(decoded.settings.holidays.all { it.on })
        assertEquals(listOf("thanksgiving", "christmas", "lunar-new-year", "mid-autumn"), decoded.settings.holidays.map { it.id })
        assertEquals(emptySet(), decoded.skippedHolidays)
        assertEquals(null, decoded.trips.single().holiday)
        assertEquals(listOf("ORD"), decoded.settings.homePlaces)
    }

    @Test
    fun `unread mail saved before the flagged field still loads`() {
        val mail = UnreadMail(
            messageKey = "a@example.com|m1",
            subject = "Hello",
            senderDomain = "personal.example",
            receivedAt = Instant.parse("2026-09-01T00:00:00Z"),
            link = "https://mail.google.com/mail/?authuser=a@example.com#all/m1",
        )
        val encoded = LedgerCodec.encode(Ledger(unread = listOf(mail)))
        assertTrue(encoded.contains("\"flagged\""))
        val legacy = encoded.replace(Regex(""",\s*"flagged"\s*:\s*(true|false)"""), "")
        assertFalse(legacy.contains("flagged"))

        val decoded = LedgerCodec.decode(legacy)
        assertFalse(decoded.unread.single().flagged)
        assertEquals(mail, decoded.unread.single())
        assertEquals(
            mail.copy(flagged = true),
            LedgerCodec.decode(LedgerCodec.encode(Ledger(unread = listOf(mail.copy(flagged = true))))).unread.single(),
        )
    }

    @Test
    fun `a reservation saved before loose still loads`() {
        val row = reservation(flight())
        val encoded = LedgerCodec.encode(Ledger(reservations = listOf(row)))
        assertTrue(encoded.contains("\"loose\""))
        val legacy = encoded.replace(Regex(""",\s*"loose"\s*:\s*(true|false)"""), "")
        assertFalse(legacy.contains("loose"))

        val decoded = LedgerCodec.decode(legacy)
        assertFalse(decoded.reservations.single().loose)
        assertEquals(row, decoded.reservations.single())
        assertTrue(
            LedgerCodec.decode(LedgerCodec.encode(Ledger(reservations = listOf(row.copy(loose = true)))))
                .reservations.single().loose,
        )
    }

    @Test
    fun `effective applies a start edit and ignores a garbage one`() {
        val row = reservation(flight())
        val moved = row.copy(edits = mapOf(EditableField.START to "2026-12-01T09:30"))
        assertEquals(LocalDateTime.parse("2026-12-01T09:30"), moved.effective().start?.value)
        assertEquals(row.parsed, moved.parsed)

        val garbage = row.copy(edits = mapOf(EditableField.START to "not-a-date"))
        assertEquals(row.start, garbage.effective().start)
    }
}
