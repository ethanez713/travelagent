package ledger

import java.time.temporal.ChronoUnit

/** A booking as a row of a trip: what it is, its particulars, and how to refer to it. */
data class BookingText(val title: String, val detail: String, val reference: List<String>)

fun Reservation.text(cities: Cities): BookingText {
    val booking = effective()
    return when {
        booking.type.isLeg -> legText(booking, cities)
        booking.type == ReservationType.LODGING -> stayText(booking, cities)
        booking.type == ReservationType.CAR -> carText(booking, cities)
        else -> visitText(booking, cities)
    }
}

private fun Reservation.legText(leg: Reservation, cities: Cities): BookingText {
    val from = cities.nameOf(leg.parsed.fromName)
    val to = cities.nameOf(leg.parsed.toName)
    val kind = leg.type.wire.replaceFirstChar { it.uppercase() }
    val title = when {
        EditableField.TITLE in edits -> name(cities)
        from != null && to != null -> "$from to $to"
        to != null -> "$kind to $to"
        from != null -> "$kind from $from"
        else -> name(cities)
    }
    val nightsAboard = departureDate()?.let { out -> arrivalDate()?.let { ChronoUnit.DAYS.between(out, it) } } ?: 0
    val leaves = leg.parsed.start?.clock?.let { stop(leg.parsed.fromName, it) }
    val lands = leg.parsed.end?.clock?.let { stop(leg.parsed.toName, it) + if (nightsAboard > 0) " +$nightsAboard" else "" }
    val times = listOfNotNull(leaves, lands).joinToString(", ")
    return BookingText(
        title = title,
        detail = times.ifEmpty { if (origin == null) "no time" else "time not in the mail" },
        reference = listOfNotNull(service?.takeIf { it != title }, leg.confirmation()),
    )
}

private fun stop(place: String?, clock: String) = listOfNotNull(shortPlace(place), clock).joinToString(" ")

private fun Reservation.stayText(stay: Reservation, cities: Cities): BookingText {
    val title = name(cities)
    val nights = nightsHeld().size
    return BookingText(
        title = title,
        detail = listOfNotNull(
            stay.stayCity(cities)?.takeIf { !title.contains(it, ignoreCase = true) },
            when (nights) {
                0 -> null
                1 -> "1 night"
                else -> "$nights nights"
            },
            stay.parsed.start?.clock?.let { "in from $it" },
            "no check-out".takeIf { stay.end == null },
        ).joinToString(", "),
        reference = listOfNotNull(
            stay.end?.date?.takeIf { nights > 0 }?.let { "to ${it.weekday()} ${it.dayOfMonth}" },
            stay.confirmation(),
        ),
    )
}

private fun Reservation.carText(car: Reservation, cities: Cities): BookingText {
    val title = if (EditableField.TITLE in edits) name(cities) else service ?: name(cities)
    val back = car.end?.let { end ->
        val place = shortPlace(car.parsed.toName).takeIf { it != shortPlace(car.parsed.fromName) }
        listOfNotNull("back", place, "${end.date.weekday()} ${end.date.dayOfMonth}", end.clock).joinToString(" ")
    }
    val out = listOfNotNull(shortPlace(car.parsed.fromName), car.parsed.start?.clock).joinToString(" ").ifEmpty { null }
    return BookingText(title, listOfNotNull(out, back).joinToString(", "), listOfNotNull(car.confirmation()))
}

private fun Reservation.visitText(visit: Reservation, cities: Cities): BookingText {
    val title = name(cities)
    val place = visit.parsed.fromName?.trim()?.takeIf { it.isNotEmpty() && !title.contains(it, ignoreCase = true) }
        ?.removePrefix("$title, ")
    return BookingText(title, listOfNotNull(visit.parsed.start?.clock, place).joinToString(", "), listOfNotNull(visit.confirmation()))
}

private fun Reservation.confirmation(): String? = parsed.confirmation?.trim()?.takeIf { it.isNotEmpty() }

/** What the nights without a bed sit between: `Ribeira Rooms out 11:00, flight Sun 11:15`. */
fun DayRow.NoBed.between(cities: Cities): String = listOfNotNull(
    if (nights.size > 1) nightsText(nights) else null,
    before?.let { stay ->
        val end = stay.effective().end
        if (end == null) "${stay.name(cities)} has no check-out" else "${stay.name(cities)} out ${end.clock.orEmpty()}".trim()
    },
    after?.effective()?.let { leg ->
        listOfNotNull(leg.type.wire, leg.start?.date?.weekday(), leg.start?.clock).joinToString(" ")
    },
).joinToString(", ")
