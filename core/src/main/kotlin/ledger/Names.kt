package ledger

/** `TP 218`, `Amtrak 171`, or the title you gave it; for a stay, who it is booked with. Null when nothing names one. */
val Reservation.service: String?
    get() {
        val booking = effective()
        val parsed = booking.parsed
        val ridden = booking.type.isLeg || booking.type == ReservationType.CAR
        if (ridden && parsed.parseConfidence == ParseConfidence.MANUAL) parsed.title.orNull()?.let { return it }
        return listOfNotNull(parsed.carrierCode.orNull() ?: parsed.provider.orNull(), parsed.serviceNumber.orNull())
            .joinToString(" ")
            .orNull()
    }

/** `ORD to DEN`, by the codes or stations the booking states. */
val Reservation.route: String?
    get() {
        val parsed = effective().parsed
        val from = shortPlace(parsed.fromName)
        val to = shortPlace(parsed.toName)
        return if (from != null && to != null && from != to) "$from to $to" else from ?: to
    }

/** What a person would call the booking. Never a confirmation code: this is said on shared screens. */
fun Reservation.name(cities: Cities): String {
    val booking = effective()
    val title = booking.parsed.title.trim()
    if (EditableField.TITLE in edits && title.isNotEmpty()) return title
    return when {
        booking.type.isLeg || booking.type == ReservationType.CAR ->
            listOfNotNull(service, route).joinToString(", ").ifEmpty { headline() }
        booking.parsed.parseConfidence == ParseConfidence.MANUAL || booking.parsed.provider.orNull() == null ->
            title.ifEmpty { headline() }
        else -> booking.parsed.fromName.venue(cities) ?: headline()
    }
}

/** A stay or a table is read as `its name, its city`; the city alone names nothing. */
private fun String?.venue(cities: Cities): String? =
    this?.substringBefore(',')?.trim()?.takeIf { it.isNotEmpty() && cities.exactCity(it) == null }

/** The city a stay says it is in, from whichever part of its place is one. */
fun Reservation.stayCity(cities: Cities): String? {
    val parsed = effective().parsed
    return listOfNotNull(parsed.fromName, parsed.toName)
        .flatMap { it.split(',').reversed() }
        .firstNotNullOfOrNull(cities::exactCity)
}

private fun String?.orNull(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
