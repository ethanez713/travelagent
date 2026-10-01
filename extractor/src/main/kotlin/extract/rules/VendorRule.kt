package extract.rules

import extract.ExtractionLayer
import extract.MimeDocument
import ledger.ParsedReservation

/**
 * L5 — one hand-written rule per vendor, per SPEC.md S3.
 *
 * Chosen by evidence, never speculatively: each rule here exists because that sender's mail was
 * measured as travel this extractor could not read. Rail and lodging were at 0% and 20% recall
 * against travel known to have happened (docs/MEASUREMENT.md), which is what S3 calls the standing
 * exception — hotel mail carries no markup, so a rule family is needed before any measurement.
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

    /**
     * The first rule that claims the message wins, and a rule that claims but recovers nothing
     * does not fall through. A vendor rule knowing its own format means an empty result is
     * evidence the format changed, not an invitation for another vendor's regexes to try.
     */
    override fun claimedBy(document: MimeDocument) = rules
        .firstOrNull { it.claims(document) }
        ?.takeUnless { it.isInformational(document) }
        ?.provider

    override fun extract(document: MimeDocument): List<ParsedReservation> =
        rules.firstOrNull { it.claims(document) }?.extract(document).orEmpty()
}

/**
 * Suffix match on a domain boundary, never a substring: `capitalonebooking.com` contains
 * `booking.com` and is a different company.
 */
internal fun MimeDocument.fromDomainEndsWith(vararg domains: String): Boolean {
    val sender = senderDomain ?: return false
    return domains.any { sender == it || sender.endsWith(".$it") }
}

internal fun cancelled(subject: String?): Boolean =
    subject?.contains(Regex("""cancel(l)?ed""", RegexOption.IGNORE_CASE)) == true

internal fun MimeDocument.subjectMatches(pattern: Regex) =
    subject?.let(pattern::containsMatchIn) == true
