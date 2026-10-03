package ledger

/**
 * The server-side filter.
 *
 * `messages.list?q=` costs the same 5 quota units whatever it excludes, and every message it
 * excludes is 20 units of `messages.get` unspent — which is what makes a twelve-month window
 * affordable at all.
 *
 * A structural filter looks like the better bet than a sender allowlist, because an allowlist
 * can only find vendors already thought of. Measured
 * against a real mailbox the structural filter alone admitted **51 of 292** messages from
 * travel vendors — Amtrak sent 42 and not one matched, because its subjects use none of those
 * words. They are not competing bets: the structural half discovers vendors nobody listed, the
 * sender half guarantees recall on the ones already known, and dropping either loses mail.
 */
object CandidateQuery {

    private val SUBJECT_WORDS = listOf(
        "confirmation", "confirmed", "itinerary", "reservation", "booking", "ticket",
        "eticket", "\"e-ticket\"", "boarding", "\"check-in\"", "trip", "flight",
        "journey", "stay", "departure",
    )

    private val BODY_PHRASES = listOf(
        "\"confirmation number\"", "\"booking reference\"", "\"reservation number\"",
        // Capital One books through partners, so the agent's name in the body identifies the
        // booking where the sending domain is indistinguishable from card statement mail.
        "\"Capital One Travel\"",
    )

    /**
     * Senders whose mail is travel by construction. Not a substitute for the structural half —
     * a vendor absent from this list is still found by subject, which is the point of having
     * both.
     */
    val vendorDomains: List<String> = listOf(
        // airlines
        "united.com", "delta.com", "aa.com", "americanairlines.com", "southwest.com",
        "jetblue.com", "alaskaair.com", "spirit.com", "flyfrontier.com", "hawaiianairlines.com",
        "britishairways.com", "ba.com", "lufthansa.com", "airfrance.com", "klm.com",
        "iberia.com", "ryanair.com", "easyjet.com", "vueling.com", "wizzair.com",
        "flytap.com", "tapairportugal.com", "swiss.com", "aerlingus.com", "flysas.com",
        "finnair.com", "norwegian.com", "brusselsairlines.com", "aircanada.com", "westjet.com",
        "turkishairlines.com", "emirates.com", "qatarairways.com", "etihad.com",
        "singaporeair.com", "cathaypacific.com", "koreanair.com", "qantas.com",
        "virginatlantic.com", "airnewzealand.com",
        // agencies and lodging
        // Found by sweeping a real mailbox rather than by listing what came to mind: Capital One
        // books under its own domain, Ryanair sends through an ESP, and a hotel chain and a
        // Japanese rail site appeared that no list of majors would have contained.
        "capitalonebooking.com", "ryanairemail.com", "eki-net.com", "room-matehotels.com",
        "egencia.com", "trip.com", "wyndhamhotels.com",
        "capitalonetravel.com", "expedia.com", "booking.com", "hotels.com", "priceline.com",
        "kayak.com", "agoda.com", "orbitz.com", "travelocity.com", "hopper.com",
        "airbnb.com", "vrbo.com", "marriott.com", "hilton.com", "hyatt.com", "ihg.com",
        "accor.com", "wyndham.com", "choicehotels.com", "bestwestern.com",
        // rail, bus, car
        "amtrak.com", "trenitalia.com", "italotreno.it", "sncf-connect.com", "renfe.com",
        "bahn.de", "eurostar.com", "raileurope.com", "trainline.com", "omio.com",
        "flixbus.com", "megabus.com", "viarail.ca",
        "hertz.com", "avis.com", "enterprise.com", "budget.com", "sixt.com", "europcar.com",
        "nationalcar.com", "alamo.com", "turo.com",
    )

    private val STRUCTURAL: String
        get() = (listOf("subject:(${SUBJECT_WORDS.joinToString(" OR ")})") + BODY_PHRASES)
            .joinToString(" OR ")

    private val SENDERS: String get() = "from:(${vendorDomains.joinToString(" OR ")})"

    /**
     * [withAttachments] admits every message carrying a file, which is what L3 — barcodes, PDFs
     * and passes — needs and what nothing before L3 can read. Measured over one twelve-month
     * mailbox it admitted 375 further messages and 7,500 quota units of `messages.get`, and cost
     * one reservation to leave out. It goes back on with the layer that can use it.
     */
    fun forWindow(months: Int, withAttachments: Boolean = false): String {
        val shape = listOfNotNull(
            STRUCTURAL,
            SENDERS,
            FLAGGED_LABEL_QUERY,
            "has:attachment".takeIf { withAttachments },
        ).joinToString(" OR ")
        return "newer_than:${months}m AND ($shape)"
    }

    /**
     * The label you apply in Gmail to a message the scan missed. The app reads it and never
     * creates it: the scope is `gmail.readonly`.
     *
     * Search spells a label by lowercasing it and turning spaces into hyphens. History records
     * and message `labelIds` carry the id (`Label_…`), which [MailSource.labelId] resolves.
     */
    const val FLAGGED_LABEL_NAME = "Trip Ledger"
    const val FLAGGED_LABEL_QUERY = "label:trip-ledger"

    /** The manual queue: a label you apply in Gmail, read but never written. */
    const val MANUAL_LABEL = "TripLedger/inbox"

    fun forLabel(label: String = MANUAL_LABEL) = "label:$label"
}
