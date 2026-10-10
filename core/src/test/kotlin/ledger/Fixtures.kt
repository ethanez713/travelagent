package ledger

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

fun flight(
    carrier: String = "UA",
    number: String = "881",
    departure: String = "2026-11-03T11:20",
    confirmation: String? = "ABC123",
    status: BookingStatus = BookingStatus.CONFIRMED,
    from: String = "San Francisco (SFO)",
    to: String = "Tokyo Narita (NRT)",
) = ParsedReservation(
    type = ReservationType.FLIGHT,
    bookingStatus = status,
    title = "$carrier $number ${from.take(3)}",
    provider = "United Airlines",
    carrierCode = carrier,
    serviceNumber = number,
    confirmation = confirmation,
    start = WallTime.dateTime(LocalDateTime.parse(departure)),
    fromName = from,
    toName = to,
)

fun lodging(
    provider: String = "Marriott",
    confirmation: String? = "H99",
    checkIn: String = "2026-11-03",
    checkOut: String = "2026-11-08",
) = ParsedReservation(
    type = ReservationType.LODGING,
    bookingStatus = BookingStatus.CONFIRMED,
    title = "$provider Tokyo",
    provider = provider,
    confirmation = confirmation,
    start = WallTime.date(LocalDate.parse(checkIn)),
    end = WallTime.date(LocalDate.parse(checkOut)),
)

fun car(
    confirmation: String? = "CAR1",
    pickup: String = "2026-11-21T10:00",
    dropoff: String = "2026-11-24T10:00",
    place: String = "Seattle (SEA)",
) = ParsedReservation(
    type = ReservationType.CAR,
    bookingStatus = BookingStatus.CONFIRMED,
    title = "Avis",
    provider = "Avis",
    confirmation = confirmation,
    start = WallTime.dateTime(LocalDateTime.parse(pickup)),
    end = WallTime.dateTime(LocalDateTime.parse(dropoff)),
    fromName = place,
    toName = place,
)

fun origin(messageId: String, receivedAt: String) = MessageOrigin(
    accountEmail = "someone@example.com",
    messageId = messageId,
    receivedAt = Instant.parse(receivedAt),
)

fun reservation(parsed: ParsedReservation, messageId: String = "m1", receivedAt: String = "2026-09-01T00:00:00Z") =
    Reservation.of(parsed, origin(messageId, receivedAt))

fun trip(
    name: String = "2026-11 Tokyo",
    start: String? = "2026-11-03",
    end: String? = "2026-11-14",
) = Trip(name, start?.let(LocalDate::parse), end?.let(LocalDate::parse))
