package ledger

import java.time.LocalDate

data class Check(
    val requirement: Requirement,
    val state: RequirementState,
    val evidence: List<Reservation>,
    val note: String,
)

data class TripReadiness(
    val trip: Trip,
    val checks: List<Check>,
    val attached: List<Reservation>,
) {
    val cancelled: List<Reservation> get() =
        attached.filter { it.bookingStatus == BookingStatus.CANCELLED }
}

/**
 * The Phase 1 slice of SPEC.md P1: an **existence test**, not a route check.
 *
 * It asks whether a non-cancelled travel reservation is dated near each end of the trip. It
 * does not know where home is, has no derived destination set and no place identity, so it
 * will call a flight to the wrong city satisfied, can only tell outbound from return by date
 * position, and has nothing to say about multi-city trips. Every result therefore reports what
 * was checked rather than a verdict — see [Check.note] and [notChecked].
 */
object Phase1Readiness {

    val notChecked = listOf(
        "whether the travel actually goes to or from the trip's destination",
        "outbound versus return direction, beyond which end of the trip a date falls near",
        "multi-city trips, connections and open-jaw itineraries",
        "lodging, ground transport, time off and travel documents",
    )

    fun evaluate(
        trip: Trip,
        reservations: List<Reservation>,
        windowDays: Long = TripAttachment.DEFAULT_WINDOW_DAYS,
    ): TripReadiness {
        val attached = reservations.filter { it.tripName == trip.name }
        val span = trip.span

        val checks = when {
            span == null -> Requirement.entries.phase1().map {
                Check(it, RequirementState.UNKNOWN, emptyList(),
                    "the trip row has no start or end date, so there is no window to look in")
            }
            trip.travelHandled -> Requirement.entries.phase1().map {
                Check(it, RequirementState.NOT_APPLICABLE, emptyList(),
                    "travel_handled is TRUE on the trip row")
            }
            else -> listOf(
                existenceCheck(Requirement.OUTBOUND_TRAVEL, attached, span.start, windowDays),
                existenceCheck(Requirement.RETURN_TRAVEL, attached, span.endInclusive, windowDays),
            )
        }
        return TripReadiness(trip, checks, attached)
    }

    private fun existenceCheck(
        requirement: Requirement,
        attached: List<Reservation>,
        anchor: LocalDate,
        windowDays: Long,
    ): Check {
        val window = (anchor..anchor).widened(windowDays)
        val evidence = attached.filter {
            it.type.isTravel &&
                it.bookingStatus != BookingStatus.CANCELLED &&
                it.start?.date?.let { d -> d in window } == true
        }
        val windowText = "${window.start}..${window.endInclusive}"
        return if (evidence.isNotEmpty()) {
            Check(requirement, RequirementState.SATISFIED, evidence,
                "a non-cancelled travel reservation departs in $windowText")
        } else {
            Check(requirement, RequirementState.MISSING, emptyList(),
                "no non-cancelled flight, rail, bus, car or ferry departs in $windowText")
        }
    }

    private fun List<Requirement>.phase1() =
        filter { it == Requirement.OUTBOUND_TRAVEL || it == Requirement.RETURN_TRAVEL }
}
