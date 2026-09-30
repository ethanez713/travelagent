package com.ezhou.travelagent

import google.GoogleApis
import google.LedgerHandle
import google.LedgerSheet
import java.time.LocalDate
import ledger.Phase1Readiness
import ledger.PlaceDirectory
import ledger.ProviderDirectory
import ledger.Reservation
import ledger.ReviewQueue
import ledger.Suppression
import ledger.Trip
import ledger.TripAttachment
import ledger.TripClusterer
import ledger.TripReadiness

/**
 * One read of the ledger: the tool-owned `Reservations` and the human-owned `Trips`/`Providers`/
 * `Places`, with attachment recomputed here rather than trusted from the sheet, since a trip added
 * after the last scan would otherwise pick up nothing (mirrors `cli` reattach). Read-only: no
 * write-back. Noise (local dining, non-travel senders) is dropped from the view, not the sheet.
 * Reservations no `Trips` row claims are grouped into suggested trips ([TripClusterer]), in memory only.
 */
data class LedgerSnapshot(
    val trips: List<Trip>,
    val reservations: List<Reservation>,
    val providers: ProviderDirectory,
    val places: PlaceDirectory,
) {
    private val placeById by lazy { places.places.associateBy { it.placeId } }

    fun readiness(today: LocalDate = LocalDate.now()): List<TripReadiness> {
        val (past, upcoming) = trips.partition { (it.endDate ?: it.startDate)?.isBefore(today) == true }
        return (upcoming.sortedWith(compareBy(nullsLast()) { it.startDate }) +
            past.sortedByDescending { it.startDate })
            .map { Phase1Readiness.evaluate(it, reservations) }
    }

    /** Airport codes and cities the trip's reservations touch, for a name that says where it goes. */
    fun destinations(trip: TripReadiness): List<String> =
        trip.attached
            .flatMap { listOf(it.toPlaceId to it.parsed.toName, it.fromPlaceId to it.parsed.fromName) }
            .mapNotNull { (id, name) -> placeLabel(id, name) }
            .distinct()
            .take(5)

    private fun placeLabel(placeId: String?, name: String?): String? {
        placeById[placeId]?.let { return it.airportCode ?: it.city ?: it.name }
        return name?.trim()?.takeIf { it.isNotEmpty() }?.substringBefore(" - ")?.trim()
    }

    val review: ReviewQueue get() = ReviewQueue.of(reservations)

    val unassigned: List<Reservation> get() = reservations.filter { it.tripName == null }
}

suspend fun loadLedger(apis: GoogleApis, handle: LedgerHandle): LedgerSnapshot {
    val sheet = LedgerSheet(apis.sheets, apis.drive)
    val trips = sheet.readTrips(handle)
    val places = sheet.readPlaces(handle)
    val attached = TripAttachment.attach(sheet.readReservations(handle), trips)
        .filterNot { Suppression.isNoise(it) }
    val suggestions = TripClusterer.suggest(attached, places, takenNames = trips.map { it.name }.toSet())
    val assigned = suggestions.flatMap { s -> s.members.map { it.reservationId to s.trip.name } }.toMap()
    val visible = attached.map { r -> assigned[r.reservationId]?.let { r.copy(tripName = it) } ?: r }
    return LedgerSnapshot(trips + suggestions.map { it.trip }, visible, sheet.readProviders(handle), places)
}

fun describe(r: Reservation): String = listOfNotNull(
    r.title.ifBlank { r.type.wire },
    r.start?.render()?.let { "· $it" },
    r.parsed.confirmation?.let { "· $it" },
    "· cancelled".takeIf { r.bookingStatus == ledger.BookingStatus.CANCELLED },
).joinToString(" ")
