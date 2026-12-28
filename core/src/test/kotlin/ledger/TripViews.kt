package ledger

import java.time.LocalDate

/** Chicago is home. */
internal val fromChicago = Settings(homePlaces = listOf("ORD"), holidays = emptyList())

internal val chicagoCities = Cities.of(fromChicago, PlaceDirectory.airports)

internal val firstOfOctober: LocalDate = LocalDate.parse("2026-10-01")

internal fun ledgerWith(trip: Trip, vararg bookings: ParsedReservation) = Ledger(
    settings = fromChicago,
    trips = listOf(trip),
    reservations = bookings.map { reservation(it).copy(tripId = trip.id, filing = Filing.FILED) },
)

internal fun tripView(trip: Trip, vararg bookings: ParsedReservation): TripView =
    dashboardOf(ledgerWith(trip, *bookings)).let { it.upcoming + it.past }.single()

internal fun dashboardOf(ledger: Ledger) = Dashboard.of(ledger, firstOfOctober, PlaceDirectory.airports)

internal fun hotel(name: String, city: String, checkIn: String, checkOut: String) =
    lodging(provider = "Booking.com", confirmation = name, checkIn = checkIn, checkOut = checkOut)
        .copy(title = name, fromName = "$name, $city")

internal fun train(departure: String, from: String, to: String) = ParsedReservation(
    type = ReservationType.RAIL,
    bookingStatus = BookingStatus.CONFIRMED,
    title = "Train",
    provider = "Rail",
    serviceNumber = "125",
    start = WallTime.dateTime(java.time.LocalDateTime.parse(departure)),
    fromName = from,
    toName = to,
)

/** Out Mon 2 Nov, back Sun 8, with nowhere to sleep on Sat 7. */
internal fun iberia(trip: Trip = Trip("2026-11 Iberia")): TripView = tripView(trip, *IBERIA)

internal val IBERIA = arrayOf(
    flight("TP", "218", "2026-11-02T17:20", from = "ORD", to = "LIS")
        .copy(end = WallTime.dateTime(java.time.LocalDateTime.parse("2026-11-03T07:05"))),
    hotel("Miradouro", "Lisbon", "2026-11-03", "2026-11-05"),
    train("2026-11-05T10:09", "Lisbon", "Porto"),
    hotel("Ribeira Rooms", "Porto", "2026-11-05", "2026-11-07"),
    flight("TP", "215", "2026-11-08T11:15", confirmation = "ZZZ999", from = "OPO", to = "ORD"),
)
