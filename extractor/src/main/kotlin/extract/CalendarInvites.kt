package extract

import ledger.BookingStatus
import ledger.ParseConfidence
import ledger.ParsedReservation
import ledger.ReservationType

/**
 * L2 — `text/calendar` attachments.
 *
 * A vendor attaching an invite has already parsed its own booking into start, end, title and
 * location, and `TZID` carries a real IANA zone, which L1 cannot recover from an ISO offset.
 *
 * What it does not carry is a typed reservation: the kind of booking has to be read out of
 * free text, so every row lands `review` by construction rather than by accident.
 */
object CalendarInvites : ExtractionLayer {

    override val name = "L2"

    /**
     * Words that name a kind of booking. `platform`, `coach` and `stay` are left out: they are
     * as common in a work invite, and a wrong leg changes a trip's dates.
     */
    private val TYPE_HINTS = listOf(
        ReservationType.FLIGHT to Regex("""\bflight\b|\bboarding pass\b|\bairlines?\b""", RegexOption.IGNORE_CASE),
        ReservationType.LODGING to Regex("""\bhotel\b|\bcheck[- ]?in\b|\blodging\b|\bhostel\b""", RegexOption.IGNORE_CASE),
        ReservationType.RAIL to Regex("""\btrain\b|\brail\b""", RegexOption.IGNORE_CASE),
        ReservationType.BUS to Regex("""\bbus\b""", RegexOption.IGNORE_CASE),
        ReservationType.FERRY to Regex("""\bferry\b|\bcruise\b""", RegexOption.IGNORE_CASE),
        ReservationType.CAR to Regex("""\bcar rental\b|\brental car\b|\bpick[- ]?up\b""", RegexOption.IGNORE_CASE),
        ReservationType.DINING to Regex("""\btable for\b|\brestaurant\b|\bdinner\b|\blunch\b""", RegexOption.IGNORE_CASE),
    )

    /**
     * Only an explicitly labelled reference is taken; an unlabelled code is a guess. It has a
     * digit or is six capitals, because `Hotel reservation: Harborview` labels a name, and a
     * name taken for a reference makes every stay there one booking.
     */
    private val CONFIRMATION = Regex(
        """(?i:confirmation|booking reference|booking ref|reservation)\s*(?i:number|code|no\.?|#)?\s*[:#]\s*""" +
            """((?=[A-Za-z-]*\d)[A-Za-z0-9][A-Za-z0-9-]{3,}|[A-Z]{6}\b)""",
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

        return ParsedReservation(
            type = summary?.let(::typeNamedIn) ?: typeNamedIn(description) ?: ReservationType.OTHER,
            bookingStatus = if (event.isCancelled) BookingStatus.CANCELLED else BookingStatus.CONFIRMED,
            title = summary ?: "Calendar invitation",
            confirmation = CONFIRMATION.find("${summary.orEmpty()} $description")?.groupValues?.get(1),
            start = start,
            end = ICalendar.end(event, start),
            fromName = event.text("LOCATION"),
            externalId = event.text("UID"),
            parseConfidence = ParseConfidence.REVIEW,
        )
    }

    private fun typeNamedIn(text: String): ReservationType? =
        TYPE_HINTS.firstOrNull { (_, words) -> words.containsMatchIn(text) }?.first
}
