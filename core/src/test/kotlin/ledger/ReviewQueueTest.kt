package ledger

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReviewQueueTest {

    private fun row(
        parsed: ParsedReservation,
        confidence: ParseConfidence,
        triage: TriageState = TriageState.UNTRIAGED,
        messageId: String = "m1",
    ) = reservation(parsed.copy(parseConfidence = confidence), messageId).copy(triageState = triage)

    @Test
    fun `the queue splits by what you would do, not by how the row was derived`() {
        val queue = ReviewQueue.of(listOf(
            row(flight(), ParseConfidence.CONFIRMED),
            row(lodging(), ParseConfidence.REVIEW, messageId = "m2"),
            row(lodging(confirmation = "H2"), ParseConfidence.UNPARSED, messageId = "m3"),
            row(flight(number = "9", confirmation = "ZZZ999"), ParseConfidence.CONFIRMED, TriageState.ACCEPTED, "m4"),
        ))

        assertEquals(1, queue.confident.size)
        assertEquals(1, queue.needsCheck.size)
        assertEquals(1, queue.unreadable.size)
        assertEquals(3, queue.size, "a row you have ruled on is not waiting on you")
    }

    @Test
    fun `merge candidates are derived from the rows, so a hand merge stops raising them`() {
        val booked = row(
            flight(number = "3604", departure = "2026-03-08T17:40", confirmation = "U97678"),
            ParseConfidence.CONFIRMED, messageId = "m1",
        )
        val moved = row(
            flight(number = "3604", departure = "2026-03-09T17:40", confirmation = "U97678"),
            ParseConfidence.CONFIRMED, messageId = "m2",
        )

        assertEquals(1, ReviewQueue.of(listOf(booked, moved)).merges.size)
        assertTrue(ReviewQueue.of(listOf(moved)).merges.isEmpty())
    }

    @Test
    fun `one relationship is one queue item, not two`() {
        val scanned = row(flight(confirmation = null), ParseConfidence.REVIEW, messageId = "m2")
        val confirmed = row(flight(), ParseConfidence.CONFIRMED, messageId = "m1")

        assertEquals(1, ReviewQueue.of(listOf(confirmed, scanned)).merges.size)
        assertEquals(1, ReviewQueue.of(listOf(scanned, confirmed)).merges.size)
    }

    @Test
    fun `rule candidates rank vendors by unread and partial mail, and ignore what parsed`() {
        val rows = List(3) { index ->
            row(lodging(provider = "Marriott", confirmation = "H$index"),
                ParseConfidence.UNPARSED, messageId = "m$index")
        } + row(lodging(provider = "Hilton"), ParseConfidence.REVIEW, messageId = "mh") +
            row(flight(), ParseConfidence.CONFIRMED, messageId = "mf")

        val ranked = ReviewQueue.of(rows).ruleCandidates

        assertEquals(listOf("provider_marriott", "provider_hilton"), ranked.map { it.providerId })
        assertEquals(3, ranked.first().unreadable)
        assertEquals(0, ranked.first().partial)
    }

    @Test
    fun `an empty ledger asks nothing of you`() {
        assertEquals(0, ReviewQueue.of(emptyList()).size)
    }
}
