package extract.rules

import extract.ExtractionLayer
import extract.MimeDocument
import extract.subjectCancels
import ledger.BookingStatus
import ledger.ParsedReservation

/**
 * L5 — one hand-written rule per vendor, for senders whose mail is measured as travel that
 * nothing above can read. Hotel and rail mail carry no markup, which is why most rules are theirs.
 */
interface VendorRule {
    val provider: String
    fun claims(document: MimeDocument): Boolean
    fun extract(document: MimeDocument): List<ParsedReservation>

    /**
     * Mail this vendor sends that carries no booking by design — a refund receipt, a delay
     * alert, a seat change, a message from the host, a reminder about a stay already recorded.
     *
     * These are recognised and correctly yield nothing, so they must not reach the failure
     * queue. Without this every vendor's ordinary correspondence reads as a broken rule, and a
     * backstop that cries wolf is one nobody reads.
     */
    fun isInformational(document: MimeDocument): Boolean = false
}

object VendorRules : ExtractionLayer {

    override val name = "L5"

    val rules: List<VendorRule> = listOf(
        AmtrakRule, SouthwestRule, UnitedRule, DeltaRule, CapitalOneTravelRule,
        BookingComRule, AirbnbRule, VrboRule, IhgRule, AvisRule, ExpediaRule,
    )

    /** A refund repeats the itinerary it pays back, and reading that would confirm it again. */
    private val REFUND = Regex("""\brefund""", RegexOption.IGNORE_CASE)

    override fun claimedBy(document: MimeDocument): String? {
        if (isRefund(document)) return null
        val claims = readings(document).mapNotNull(::claim)
        return claims.firstOrNull()?.takeUnless { (rule, reading) -> rule.isInformational(reading) }?.first?.provider
    }

    override fun extract(document: MimeDocument): List<ParsedReservation> {
        if (isRefund(document)) return emptyList()
        return readings(document).mapNotNull(::claim)
            .firstNotNullOfOrNull { (rule, reading) -> rule.extract(reading).ifEmpty { null } }.orEmpty()
    }

    /** The plain-text part can be a stub that says to open the HTML, so both are tried. */
    private fun readings(document: MimeDocument) = sequenceOf(document, document.htmlOnly()).filterNotNull()

    /**
     * The first rule that claims a reading wins, and one that claims but recovers nothing does
     * not fall through. A vendor rule knowing its own format means an empty result is evidence
     * the format changed, not an invitation for another vendor's regexes to try.
     */
    private fun claim(reading: MimeDocument) = rules.firstOrNull { it.claims(reading) }?.let { it to reading }

    private fun isRefund(document: MimeDocument) =
        document.subjectMatches(REFUND) && !document.subjectCancels
}

/**
 * Suffix match on a domain boundary, never a substring: `capitalonebooking.com` contains
 * `booking.com` and is a different company.
 */
internal fun MimeDocument.fromDomainEndsWith(vararg domains: String): Boolean {
    val sender = senderDomain ?: return false
    return domains.any { sender == it || sender.endsWith(".$it") }
}

internal fun MimeDocument.subjectStatus(): BookingStatus =
    if (subjectCancels) BookingStatus.CANCELLED else BookingStatus.CONFIRMED

internal fun MimeDocument.subjectMatches(pattern: Regex) =
    subject?.let(pattern::containsMatchIn) == true
