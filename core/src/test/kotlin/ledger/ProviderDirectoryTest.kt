package ledger

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ProviderDirectoryTest {

    private val directory = ProviderDirectory.builtIn

    @Test
    fun `every ESP subdomain a vendor sends through resolves to one id`() {
        listOf("amtrak.com", "acn.amtrak.com", "email.acn.amtrak.com")
            .forEach { assertEquals("provider_amtrak", directory.resolve(it, null), it) }
        assertEquals("provider_southwest", directory.resolve("ifly.southwest.com", null))
        assertEquals("provider_vrbo", directory.resolve("eg.vrbo.com", null))
        assertEquals("provider_united", directory.resolve("enews.united.com", null))
    }

    @Test
    fun `a domain is matched on a label boundary, never as a substring`() {
        assertEquals("provider_booking_com", directory.resolve("booking.com", null))
        assertEquals("provider_capitalonebooking", directory.resolve("mail.capitalonebooking.example", null))
    }

    @Test
    fun `a brand mailing from a domain that is not its name needs a row, and has one`() {
        assertEquals("provider_capital_one_travel", directory.resolve("capitalonebooking.com", null))
        assertEquals("provider_capital_one_travel", directory.resolve("notification.capitalone.com", null))
        assertEquals("provider_ryanair", directory.resolve("ryanairemail.com", null))
    }

    @Test
    fun `an unlisted vendor still normalises, because the registrable domain is the id`() {
        assertEquals("provider_marriott", directory.resolve("e.marriott.com", null))
        assertEquals("provider_japan_rail", directory.resolve("ticket.japan-rail.co.jp", null))
        assertEquals("provider_italotreno", directory.resolve("italotreno.it", null))
    }

    @Test
    fun `a listed display name beats the envelope, so a vendor's own spelling cannot split a row`() {
        assertEquals("provider_united", directory.resolve(null, "United Airlines"))
        assertEquals("provider_united", directory.resolve(null, "united"))
        assertEquals("provider_united", directory.resolve("capitalonebooking.com", "United Airlines"))
    }

    @Test
    fun `an unlisted name loses to the envelope, so an agency's bookings key under the agency`() {
        // The hotel's own name is not what the row is keyed on: the confirmation in the mail is
        // the agency's reference, and the same booking always arrives down the same channel.
        assertEquals("provider_booking_com", directory.resolve("booking.com", "Hotel Miravalle"))
    }

    @Test
    fun `an unlisted name with no envelope still derives an id`() {
        assertEquals("provider_ghibli_museum", directory.resolve(null, "Ghibli Museum"))
        assertNull(directory.resolve(null, null))
        assertNull(directory.resolve(null, "  "))
    }

    @Test
    fun `a hand-edited row overrides the built-in it shares an id with`() {
        val edited = ProviderDirectory.builtIn.mergedWith(
            listOf(Provider("provider_ihg", "IHG", ProviderKind.HOTEL, listOf("ihg.com", "ihgrewards.test")))
        )
        assertEquals("provider_ihg", edited.resolve("mail.ihgrewards.test", null))
        assertEquals(ProviderDirectory.BUILT_IN.size, edited.providers.size)
    }

    @Test
    fun `a personal mail host is not a vendor`() {
        // A forward whose innermost message is a person leaves their mail host as the only
        // sender. Keying on it puts unrelated bookings under one id and ranks `provider_gmail`
        // in the review queue as a vendor to write a rule for.
        assertNull(directory.resolve("gmail.com", null))
        assertNull(directory.resolve("mail.yahoo.com", null))

        // The parse's own words still win, and a real vendor is unaffected.
        assertEquals("provider_united", directory.resolve("gmail.com", "United Airlines"))
        assertEquals("provider_marriott", directory.resolve("e.marriott.com", null))
    }
}
