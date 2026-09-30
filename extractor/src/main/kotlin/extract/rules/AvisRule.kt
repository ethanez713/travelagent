package extract.rules

import extract.MimeDocument
import extract.TextDates
import ledger.BookingStatus
import ledger.ParseConfidence
import ledger.ParsedReservation
import ledger.ReservationType

/**
 * Avis is HTML with no markup, in two layouts: a confirmation states `PICK UP <stamp> DROP OFF
 * <stamp>` with the branch under `PICK UP LOCATION`, while a modification states `Pick Up Location
 * <branch> <stamp>` and `Drop Off Location <branch> <stamp>` (which is where a one-way rental's two
 * airports show). Both are handled by splitting the flattened text at `Drop Off` and reading a
 * full `<Mon> <d>, <yyyy> at <h>:<mm> <AM/PM>` stamp and an airport code from each side — the stamp
 * shape is what keeps a branch's hours-of-operation time from being read as the pick-up time.
 */
object AvisRule : VendorRule {

    override val provider = "Avis"

    private val PICK_UP = Regex("""Pick ?Up""", RegexOption.IGNORE_CASE)
    private val DROP_OFF = Regex("""Drop ?Off""", RegexOption.IGNORE_CASE)
    private val STAMP = Regex("""[A-Za-z]{3,9}\s+\d{1,2},?\s+\d{4}\s+at\s+\d{1,2}:\d{2}\s*[AP]M""", RegexOption.IGNORE_CASE)
    private val AIRPORT_CODE = Regex(""",\s?([A-Z]{3})\b""")
    private val CONFIRMATION = Regex("""(?:Confirmation:|reservation\s*#)\s*([A-Z0-9]{6,})""", RegexOption.IGNORE_CASE)
    private val INFORMATIONAL = Regex("""e-?receipt|receipt|rate your|survey|thank you for renting""", RegexOption.IGNORE_CASE)

    override fun isInformational(document: MimeDocument) = document.subjectMatches(INFORMATIONAL)

    override fun claims(document: MimeDocument) =
        document.fromDomainEndsWith("avis.com") && DROP_OFF.containsMatchIn(flatten(document))

    override fun extract(document: MimeDocument): List<ParsedReservation> {
        val text = flatten(document)
        val dropAt = DROP_OFF.find(text)?.range?.first ?: return emptyList()
        val pickAt = PICK_UP.find(text, 0)?.range?.first?.takeIf { it < dropAt } ?: return emptyList()
        val pickupText = text.substring(pickAt, dropAt)
        val dropoffText = text.substring(dropAt)

        val start = STAMP.find(pickupText)?.value?.let(TextDates::wallTime) ?: return emptyList()
        val from = airport(pickupText)
        return listOf(
            ParsedReservation(
                type = ReservationType.CAR,
                bookingStatus = if (cancelled(document.subject)) BookingStatus.CANCELLED else BookingStatus.CONFIRMED,
                title = document.subject?.take(80) ?: "Avis car rental",
                provider = provider,
                confirmation = CONFIRMATION.find("${document.subject.orEmpty()} $text")?.groupValues?.get(1),
                start = start,
                end = STAMP.find(dropoffText)?.value?.let(TextDates::wallTime),
                fromName = from,
                toName = airport(dropoffText) ?: from,
                parseConfidence = ParseConfidence.REVIEW,
            )
        )
    }

    private fun airport(region: String) = AIRPORT_CODE.find(region)?.groupValues?.get(1)

    private fun flatten(document: MimeDocument) = document.plainText().replace(Regex("""\s+"""), " ")
}
