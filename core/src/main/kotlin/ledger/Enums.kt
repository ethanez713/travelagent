package ledger

/** Every enum here is closed and its wire form is the value written into a sheet cell. */
interface WireEnum {
    val wire: String
}

private inline fun <reified E> parse(wire: String, values: Array<E>): E where E : Enum<E>, E : WireEnum =
    values.firstOrNull { it.wire == wire }
        ?: throw IllegalArgumentException("not a ${E::class.simpleName}: '$wire'")

enum class ReservationType(override val wire: String) : WireEnum {
    FLIGHT("flight"), LODGING("lodging"), RAIL("rail"), BUS("bus"), CAR("car"),
    FERRY("ferry"), EVENT("event"), DINING("dining"), ACTIVITY("activity"), OTHER("other");

    val isTravel: Boolean get() = this in TRAVEL

    companion object {
        val TRAVEL = setOf(FLIGHT, RAIL, BUS, CAR, FERRY)
        fun of(wire: String) = parse(wire, entries.toTypedArray())
    }
}

enum class BookingStatus(override val wire: String) : WireEnum {
    CONFIRMED("confirmed"), HELD("held"), CANCELLED("cancelled");

    companion object { fun of(wire: String) = parse(wire, entries.toTypedArray()) }
}

enum class ParseConfidence(override val wire: String) : WireEnum {
    CONFIRMED("confirmed"), REVIEW("review"), UNPARSED("unparsed"), MANUAL("manual");

    companion object { fun of(wire: String) = parse(wire, entries.toTypedArray()) }
}

enum class TriageState(override val wire: String) : WireEnum {
    UNTRIAGED("untriaged"), ACCEPTED("accepted"), REJECTED("rejected");

    companion object { fun of(wire: String) = parse(wire, entries.toTypedArray()) }
}

enum class Precision(override val wire: String) : WireEnum {
    DATE("date"), DATETIME("datetime");

    companion object { fun of(wire: String) = parse(wire, entries.toTypedArray()) }
}

enum class TripStatus(override val wire: String) : WireEnum {
    IDEA("idea"), DRAFT("draft"), BOOKED("booked");

    companion object { fun of(wire: String) = parse(wire, entries.toTypedArray()) }
}

enum class Requirement(override val wire: String) : WireEnum {
    OUTBOUND_TRAVEL("outbound_travel"), RETURN_TRAVEL("return_travel"),
    LODGING_COVERAGE("lodging_coverage"), GROUND_TRANSPORT("ground_transport"),
    TIME_OFF_REQUESTED("time_off_requested"), TIME_OFF_APPROVED("time_off_approved"),
    TRAVEL_DOCUMENTS("travel_documents");

    companion object { fun of(wire: String) = parse(wire, entries.toTypedArray()) }
}

enum class RequirementState(override val wire: String) : WireEnum {
    SATISFIED("satisfied"), MISSING("missing"), UNKNOWN("unknown"),
    AT_RISK("at_risk"), NOT_APPLICABLE("not_applicable");

    companion object { fun of(wire: String) = parse(wire, entries.toTypedArray()) }
}

enum class ProviderKind(override val wire: String) : WireEnum {
    AIRLINE("airline"), HOTEL("hotel"), RAIL("rail"), BUS("bus"), CAR("car"),
    FERRY("ferry"), AGENCY("agency"), VENUE("venue"), OTHER("other");

    companion object { fun of(wire: String) = parse(wire, entries.toTypedArray()) }
}

/** Why two or more rows might be one booking, and a human has to say (DATA-MODEL.md §6). */
enum class MergeReason(override val wire: String) : WireEnum {
    /** One parse's keys reached several existing rows at once. */
    AMBIGUOUS_KEYS("ambiguous_keys"),

    /** One reference, and a field the key is built from has moved — the airline changed your flight. */
    REBOOKING("rebooking"),

    /** The same journey described two ways, where one description carries no reference to key on. */
    DIFFERENT_EVIDENCE("different_evidence"),

    /** A cancelled booking and the one bought to replace it, under a wholly new reference. */
    REPLACEMENT("replacement");

    companion object { fun of(wire: String) = parse(wire, entries.toTypedArray()) }
}

enum class PlaceKind(override val wire: String) : WireEnum {
    AIRPORT("airport"), STATION("station"), PORT("port"), CITY("city"),
    LODGING("lodging"), VENUE("venue"), OTHER("other");

    companion object { fun of(wire: String) = parse(wire, entries.toTypedArray()) }
}
