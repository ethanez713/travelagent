package ledger

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CandidateQueryTest {

    @Test
    fun `the default query does not ask for attachments no layer can read`() {
        val query = CandidateQuery.forWindow(12)
        assertFalse(query.contains("has:attachment"), query)
        assertTrue(query.contains("newer_than:12m"), query)
        assertTrue(query.contains("confirmation"), query)
    }

    @Test
    fun `both halves are present, because either alone loses mail`() {
        val query = CandidateQuery.forWindow(12)
        assertTrue(query.contains("subject:("), "the structural half finds unlisted vendors")
        assertTrue(query.contains("from:("), "the sender half guarantees recall on known ones")
    }

    @Test
    fun `the label you apply is a third alternative, searched by its Gmail spelling`() {
        assertEquals("Trip Ledger", CandidateQuery.FLAGGED_LABEL_NAME)
        val clause = CandidateQuery.forWindow(12).substringAfter("AND (").removeSuffix(")")
        assertTrue(clause.split(" OR ").contains(CandidateQuery.FLAGGED_LABEL_QUERY), clause)
        assertEquals("label:trip-ledger", CandidateQuery.FLAGGED_LABEL_QUERY)
    }

    @Test
    fun `a vendor whose subjects use none of the words is still reached by sender`() {
        assertTrue(CandidateQuery.forWindow(12).contains("amtrak.com"))
    }

    @Test
    fun `the agent name Capital One books under is matched in the body`() {
        assertTrue(CandidateQuery.forWindow(12).contains("\"Capital One Travel\""))
    }

    @Test
    fun `vendors found by sweeping the mailbox are listed, not only the ones thought of`() {
        val query = CandidateQuery.forWindow(12)
        // Ryanair sends through an ESP; a domain list built from brand names alone misses it.
        assertTrue(query.contains("ryanairemail.com"), "the ESP a known airline actually sends from")
        assertTrue(query.contains("capitalonebooking.com"), "where Capital One bookings arrive")
        assertTrue(!query.contains("notification.capitalone.com"), "card servicing mail is not asked for by sender")
    }

    @Test
    fun `the query stays inside a URL-safe length`() {
        assertTrue(CandidateQuery.forWindow(12).length < 2000, "length ${CandidateQuery.forWindow(12).length}")
    }

    @Test
    fun `attachments can be asked for, ready for the layer that opens them`() {
        assertTrue(CandidateQuery.forWindow(12, withAttachments = true).contains("has:attachment"))
    }

    @Test
    fun `the window is the caller's, not a constant`() {
        assertTrue(CandidateQuery.forWindow(3).contains("newer_than:3m"))
    }

    @Test
    fun `the label queue is read by label, never by sender`() {
        assertTrue(CandidateQuery.forLabel().contains("label:TripLedger/inbox"))
    }
}
