package extract

import ledger.BookingStatus
import ledger.ParseConfidence
import ledger.ParsedReservation
import ledger.ReservationType

/**
 * L2 — `text/calendar` attachments (SPEC.md S3).
 *
 * A vendor attaching an invite has already parsed its own booking into start, end, title and
 * location, and `TZID` carries a real IANA zone, which L1 cannot recover from an ISO offset.
 *
 * What it does not carry is a typed reservation: the kind of booking has to be read out of
 * free text, so every row lands `review` by construction rather than by accident — the same
 * rule S6 applies to calendar events.
 */
object CalendarInvites : ExtractionLayer {

    override val name = "L2"

    private val TYPE_HINTS = listOf(
        ReservationType.FLIGHT to Regex("""\bflight\b|\bboarding\b|\bairlines?\b""", RegexOption.IGNORE_CASE),
        ReservationType.LODGING to Regex("""\bhotel\b|\bcheck[- ]?in\b|\bstay\b|\blodging\b|\bhostel\b""", RegexOption.IGNORE_CASE),
        ReservationType.RAIL to Regex("""\btrain\b|\brail\b|\bplatform\b""", RegexOption.IGNORE_CASE),
        ReservationType.BUS to Regex("""\bbus\b|\bcoach\b""", RegexOption.IGNORE_CASE),
        ReservationType.FERRY to Regex("""\bferry\b|\bcruise\b""", RegexOption.IGNORE_CASE),
        ReservationType.CAR to Regex("""\bcar rental\b|\brental car\b|\bpick[- ]?up\b""", RegexOption.IGNORE_CASE),
        ReservationType.DINING to Regex("""\btable\b|\brestaurant\b|\bdinner\b|\blunch\b""", RegexOption.IGNORE_CASE),
    )

    /** Only an explicitly labelled reference is taken; an unlabelled code is a guess. */
    private val CONFIRMATION = Regex(
        """(?:confirmation|booking reference|booking ref|reservation)\s*(?:number|code|no\.?|#)?\s*[:#]\s*([A-Za-z0-9][A-Za-z0-9-]{3,})""",
        RegexOption.IGNORE_CASE,
    )

    override fun claimedBy(document: MimeDocument) =
        "calendar attachment".takeIf { document.calendarParts.isNotEmpty() }

    override fun extract(document: MimeDocument): List<ParsedReservation> =
        document.calendarParts
            .flatMap(ICalendar::events)
            .mapNotNull(::toReservation)
            .distinct()

    private fun toReservation(event: VEvent): ParsedReservation? {
        val start = ICalendar.time(event.property("DTSTART"))
        val summary = event.text("SUMMARY")
        if (start == null && summary == null) return null

        val description = event.text("DESCRIPTION").orEmpty()
        val haystack = "${summary.orEmpty()} $description"

        return ParsedReservation(
            type = TYPE_HINTS.firstOrNull { it.second.containsMatchIn(haystack) }?.first
                ?: ReservationType.OTHER,
            bookingStatus = if (event.text("STATUS").equals("CANCELLED", ignoreCase = true))
                BookingStatus.CANCELLED else BookingStatus.CONFIRMED,
            title = summary ?: "Calendar invitation",
            confirmation = CONFIRMATION.find(haystack)?.groupValues?.get(1),
            start = start,
            end = ICalendar.time(event.property("DTEND")),
            fromName = event.text("LOCATION"),
            externalId = event.text("UID"),
            parseConfidence = ParseConfidence.REVIEW,
        )
    }
}
