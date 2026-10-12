package ledger

import java.time.Instant
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LedgerCodecTest {
    @Test
    fun `a ledger with every field populated round trips equal`() {
        val planned = trip(name = "Portland", start = "2026-11-21", end = "2026-11-29").copy(
            id = "trip_fixed",
            destination = "Portland",
            notes = "train week",
            marks = mapOf(ChecklistItem.GETTING_AROUND to Mark(Mark.Kind.NOT_NEEDED, "walking")),
            customItems = listOf(CustomItem("c1", "passport", done = true)),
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
            settings = Settings(homePlaces = listOf("Chicago", "ORD"), regions = listOf(Region("Pacific Northwest", listOf("SEA", "PDX")))),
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
        )

        assertEquals(ledger, LedgerCodec.decode(LedgerCodec.encode(ledger)))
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
