package ledger

import kotlinx.serialization.Serializable

/** [wire] is the spelling used outside the code: dedup keys, reports, logs and labels. */
interface WireEnum {
    val wire: String
}

@Serializable
enum class ReservationType(override val wire: String) : WireEnum {
    FLIGHT("flight"), LODGING("lodging"), RAIL("rail"), BUS("bus"), CAR("car"),
    FERRY("ferry"), EVENT("event"), DINING("dining"), ACTIVITY("activity"), OTHER("other");

    val isTravel: Boolean get() = this in TRAVEL

    /** A leg moves the traveler. A car rental is travel, and it is not a leg. */
    val isLeg: Boolean get() = this in LEG

    companion object {
        val TRAVEL = setOf(FLIGHT, RAIL, BUS, CAR, FERRY)
        val LEG = setOf(FLIGHT, RAIL, BUS, FERRY)
    }
}

@Serializable
enum class BookingStatus(override val wire: String) : WireEnum {
    CONFIRMED("confirmed"), HELD("held"), CANCELLED("cancelled");
}

@Serializable
enum class ParseConfidence(override val wire: String) : WireEnum {
    CONFIRMED("confirmed"), REVIEW("review"), UNPARSED("unparsed"), MANUAL("manual");
}

@Serializable
enum class Precision(override val wire: String) : WireEnum {
    DATE("date"), DATETIME("datetime");
}

/** Why two or more rows might be one booking, and a human has to say. */
enum class MergeReason(override val wire: String) : WireEnum {
    /** One reference, and a field the key is built from has moved — the airline changed your flight. */
    REBOOKING("rebooking"),

    /** The same journey described two ways, where one description carries no reference to key on. */
    DIFFERENT_EVIDENCE("different_evidence"),

    /** A cancelled booking and the one bought to replace it, under a wholly new reference. */
    REPLACEMENT("replacement");
}
