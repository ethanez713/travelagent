package ledger

import java.time.LocalDate
import java.util.Locale

data class Stop(val city: String, val code: String, val arrived: LocalDate)

object TripStops {
    fun of(members: List<Reservation>, cities: Cities): List<Stop> {
        val legs = travelLegs(activeMembers(members))
        val stops = mutableListOf<Stop>()
        for (index in legs.indices) {
            val stop = stopOf(legs[index], legs.getOrNull(index + 1), cities) ?: continue
            // A repeat with another city between it is a new stop; only an uninterrupted run is one stay.
            if (stops.lastOrNull()?.city == stop.city) continue
            stops += stop
        }
        return stops
    }
}

/** An app-given name starts with `yyyy-MM `; a typed name is kept as stored. */
fun tripTitle(trip: Trip, stops: List<Stop>): String {
    if (!MONTH_PREFIX.containsMatchIn(trip.name)) return trip.name
    if (stops.isEmpty()) return trip.displayName
    val chosen = stops.distinctBy { it.city }
    val cities = chosen.joinToString(ARROW) { it.city }
    if (cities.length <= MAX_CITY_CHARS) return cities
    val codes = chosen.map { it.code }
    val head = codes.take(MAX_CODES).joinToString(ARROW)
    val more = codes.size - MAX_CODES
    return if (more > 0) "$head +$more" else head
}

private fun stopOf(leg: Reservation, next: Reservation?, cities: Cities): Stop? {
    val toName = leg.effective().parsed.toName
    val city = cities.cityOf(toName)?.let(::titleCity) ?: return null
    val arrived = leg.arrivalDate() ?: return null
    if (cities.isHome(toName)) return null
    if (next != null) {
        val leaves = next.departureDate() ?: return null
        if (leaves <= arrived) return null
    }
    return Stop(city, codeOf(leg, city, cities), arrived)
}

private fun codeOf(leg: Reservation, city: String, cities: Cities): String {
    val short = shortPlace(leg.effective().parsed.toName)
    if (short != null && short.isCode()) return short
    val placed = leg.toPlaceId?.let { id ->
        cities.places.places.firstOrNull { it.placeId == id }?.airportCode
    }
    if (!placed.isNullOrBlank()) return placed.uppercase(Locale.ROOT)
    return city.take(3).uppercase(Locale.ROOT)
}

private fun titleCity(city: String): String =
    city.split(' ').joinToString(" ") { word -> word.replaceFirstChar { it.titlecase() } }

private fun String.isCode(): Boolean = length == 3 && all { it.isLetter() && it.isUpperCase() }

private const val ARROW = " → "
private const val MAX_CITY_CHARS = 24
private const val MAX_CODES = 4
