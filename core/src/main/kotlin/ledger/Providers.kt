package ledger

/** One row of the `Providers` tab (DATA-MODEL.md §2). */
data class Provider(
    val providerId: String,
    val displayName: String,
    val kind: ProviderKind = ProviderKind.OTHER,
    val domains: List<String> = emptyList(),
    val notes: String? = null,
)

/**
 * Sender domain and parsed vendor name to one `provider_id`, per SPEC.md §03 "Why `provider_id`
 * and not the sender domain".
 *
 * Normalisation is derivation first and a table second. The registrable domain already collapses
 * every ESP subdomain a chain sends through — `acn.amtrak.com`, `enews.united.com` and
 * `ifly.southwest.com` all reduce to the brand — so the table is not a directory of every vendor
 * that will ever write. It holds the cases derivation gets wrong: a brand mailing from a domain
 * that is not its name (`capitalonebooking.com`, `ryanairemail.com`), and a brand spanning
 * several registrable domains.
 *
 * That is also why a table hit beats derivation and a name is tried before an envelope: a row is
 * a fact somebody asserted, and between two guesses the envelope is the steadier one — a display
 * name is free text out of vendor markup.
 */
class ProviderDirectory(val providers: List<Provider>) {

    private val byDomain: List<Pair<String, String>> = providers
        .flatMap { provider -> provider.domains.map { it.lowercase().trim('.') to provider.providerId } }

    private val byName: Map<String, String> = providers
        .flatMap { provider ->
            (listOf(provider.displayName, provider.providerId.removePrefix(PREFIX)))
                .map { slug(it) to provider.providerId }
        }
        .filterNot { it.first.isEmpty() }
        .toMap()

    fun resolve(senderDomain: String?, providerName: String?): String? {
        providerName?.let { byName[slug(it)] }?.let { return it }
        senderDomain?.let(::listed)?.let { return it }
        senderDomain?.takeUnless(::isPersonalMailHost)
            ?.let(::registrableDomain)?.let { return PREFIX + slug(it) }
        val derived = providerName?.let(::slug).orEmpty()
        return if (derived.isEmpty()) null else PREFIX + derived
    }

    /** Suffix match on a label boundary, never a substring: `capitalonebooking.com` is not `booking.com`. */
    private fun listed(senderDomain: String): String? {
        val sender = senderDomain.lowercase().trim('.')
        return byDomain
            .filter { (domain, _) -> sender == domain || sender.endsWith(".$domain") }
            .maxByOrNull { it.first.length }
            ?.second
    }

    /** Merges hand-edited rows over the built-ins, by `provider_id`. */
    fun mergedWith(edited: List<Provider>): ProviderDirectory =
        ProviderDirectory((providers + edited).associateBy { it.providerId }.values.toList())

    companion object {
        const val PREFIX = "provider_"

        /**
         * A person forwarding a booking sends from their own mail host, and a forward whose
         * innermost message is a person rather than a vendor leaves that host as the only
         * sender there is. `provider_gmail` is not a vendor: it ranks in the review queue as
         * one, and it keys unrelated bookings together.
         */
        private val PERSONAL_MAIL_HOSTS = setOf(
            "gmail.com", "googlemail.com", "outlook.com", "hotmail.com", "live.com",
            "yahoo.com", "ymail.com", "icloud.com", "me.com", "aol.com", "proton.me",
            "protonmail.com", "fastmail.com", "gmx.com", "zoho.com",
        )

        fun isPersonalMailHost(domain: String): Boolean {
            val sender = domain.lowercase().trim('.')
            return PERSONAL_MAIL_HOSTS.any { sender == it || sender.endsWith(".$it") }
        }

        /**
         * Two-label suffixes that are registries rather than registrable names, so
         * `japan-rail.co.jp` reduces to `japan_rail` and not to `co`. Not a public-suffix list —
         * one is 10,000 lines and its absence costs a wrong slug on a domain nobody has sent from.
         */
        private val REGISTRY_SUFFIXES = setOf(
            "co.uk", "org.uk", "ac.uk", "co.jp", "ne.jp", "or.jp", "com.au", "net.au",
            "co.nz", "com.br", "com.mx", "co.in", "com.cn", "com.tr", "co.za", "com.sg",
            "com.hk", "co.kr", "com.ar", "co.il",
        )

        fun registrableDomain(domain: String): String? {
            val labels = domain.lowercase().trim('.').split('.').filter { it.isNotEmpty() }
            if (labels.size < 2) return null
            val depth = if (labels.takeLast(2).joinToString(".") in REGISTRY_SUFFIXES) 3 else 2
            if (labels.size < depth) return null
            return labels[labels.size - depth]
        }

        /**
         * Seeded at sheet creation and editable from there on. Every row is a vendor this
         * mailbox was measured to use (docs/MEASUREMENT.md) whose mail derivation alone would key
         * under more than one id.
         */
        val BUILT_IN = listOf(
            Provider("provider_amtrak", "Amtrak", ProviderKind.RAIL, listOf("amtrak.com")),
            Provider("provider_southwest", "Southwest Airlines", ProviderKind.AIRLINE,
                listOf("southwest.com", "iflyswa.com")),
            Provider("provider_united", "United Airlines", ProviderKind.AIRLINE,
                listOf("united.com", "unitedairlines.com")),
            Provider("provider_capital_one_travel", "Capital One Travel", ProviderKind.AGENCY,
                listOf("capitalonetravel.com", "capitalonebooking.com", "notification.capitalone.com"),
                "Books through partners, so its mail arrives under three unrelated domains"),
            Provider("provider_booking_com", "Booking.com", ProviderKind.AGENCY, listOf("booking.com")),
            Provider("provider_airbnb", "Airbnb", ProviderKind.AGENCY, listOf("airbnb.com")),
            Provider("provider_vrbo", "Vrbo", ProviderKind.AGENCY, listOf("vrbo.com", "homeaway.com")),
            Provider("provider_ihg", "IHG Hotels & Resorts", ProviderKind.HOTEL, listOf("ihg.com")),
            Provider("provider_ryanair", "Ryanair", ProviderKind.AIRLINE,
                listOf("ryanair.com", "ryanairemail.com")),
            Provider("provider_tap", "TAP Air Portugal", ProviderKind.AIRLINE,
                listOf("flytap.com", "tapairportugal.com")),
            Provider("provider_avis", "Avis", ProviderKind.CAR, listOf("avis.com")),
            Provider("provider_expedia", "Expedia", ProviderKind.AGENCY, listOf("expedia.com")),
        )

        val builtIn = ProviderDirectory(BUILT_IN)
    }
}
