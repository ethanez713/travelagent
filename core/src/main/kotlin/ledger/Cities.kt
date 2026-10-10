package ledger

import java.util.Locale

/**
 * City identity for checklist and clustering (docs/SPEC.md "Places compare by city").
 * A metro code resolves to its metro rather than the airport table's municipality, because
 * Dulles and Baltimore are not "not Washington".
 */
class Cities(val places: PlaceDirectory, home: List<String>, regions: List<Region> = emptyList()) {
    val home: List<String> = home.map { it.trim() }.filter { it.isNotEmpty() }

    private val regionOf: Map<String, String> = regions.flatMap { region ->
        region.places.mapNotNull(::placeCity).map { it to region.name.trim().lowercase(Locale.ROOT) }
    }.toMap()

    /** A place in one of your regions is that region: you move within it without a booking. */
    fun cityOf(name: String?): String? = placeCity(name)?.let { regionOf[it] ?: it }

    private fun placeCity(name: String?): String? {
        val text = name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val code = statedCode(text)
        if (code != null) {
            cityForCode(code)?.let { return it }
            if (text.length == 3 && text.all { it.isLetter() }) return null
        } else {
            namedAirport(text)?.let { return it }
        }
        return normalize(text)
    }

    /** True when [name]'s code equals a home code, or its city equals a home entry's city. */
    fun isHome(name: String?): Boolean {
        val text = name?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val code = statedCode(text)
        val city = cityOf(text)
        return home.any { entry ->
            val entryCode = statedCode(entry)
            if (code != null && entryCode != null && code == entryCode) return@any true
            val entryCity = cityOf(entry)
            city != null && entryCity != null && city == entryCity
        }
    }

    private fun namedAirport(text: String): String? {
        val place = places.resolve(text) ?: return null
        if (place.kind != PlaceKind.AIRPORT) return null
        return place.airportCode?.let { cityForCode(it) }
    }

    private fun cityForCode(code: String): String? {
        METRO[code]?.let { return it }
        val place = places.resolve(code) ?: return null
        if (!code.equals(place.airportCode, ignoreCase = true)) return null
        val city = place.city?.substringBefore('/') ?: return null
        return normalize(city)
    }

    private fun statedCode(text: String): String? {
        PAREN.find(text)?.groupValues?.get(1)?.let { return it.uppercase(Locale.ROOT) }
        val trimmed = text.trim()
        if (trimmed.length == 3 && trimmed.all { it.isLetter() }) return trimmed.uppercase(Locale.ROOT)
        return null
    }

    private fun normalize(raw: String): String? {
        val withoutParen = raw.replace(PAREN_BLOCK, " ")
        val comma = withoutParen.indexOf(',')
        val dash = withoutParen.indexOf(" - ")
        val cut = listOf(comma, dash).filter { it >= 0 }.minOrNull()
        val head = if (cut == null) withoutParen else withoutParen.substring(0, cut)
        val collapsed = unaccented(head.lowercase(Locale.ROOT)).replace(WHITESPACE, " ").trim()
        return collapsed.takeIf { it.isNotEmpty() }?.let(::leadingCity)
    }

    /**
     * `washington dc` and `porto campanha` name a city and then say more. A metro is taken
     * first, because the airport table also lists `Washington DC` as a city of its own; after
     * that the longest run of leading words that is a city wins, so `san jose del cabo` is not
     * San Jose. A name that opens with no city stays as written.
     */
    private fun leadingCity(text: String): String {
        METRO_CITIES.firstOrNull { text == it || text.startsWith("$it ") }?.let { return it }
        val words = text.split(' ')
        for (count in words.size downTo 1) {
            val head = words.take(count).joinToString(" ")
            if (head.length >= SHORTEST_CITY && head in places.cityNames) return head
        }
        return text
    }


    companion object {
        private val PAREN = Regex("""\(([A-Za-z]{3})\)""")
        private val PAREN_BLOCK = Regex("""\s*\([A-Za-z]{3}\)\s*""")
        private val WHITESPACE = Regex("""\s+""")

        /** Below this a leading word is as likely a particle (`po`, `la`) as a city. */
        private const val SHORTEST_CITY = 4

        private val METRO: Map<String, String> = listOf(
            "washington" to listOf("DCA", "IAD", "BWI", "WAS"),
            "new york" to listOf("JFK", "LGA", "EWR", "NYP"),
            "chicago" to listOf("ORD", "MDW"),
            "boston" to listOf("BOS", "BBY"),
            "london" to listOf("LHR", "LGW", "STN", "LTN", "LCY"),
            "paris" to listOf("CDG", "ORY"),
            "tokyo" to listOf("NRT", "HND"),
            "milan" to listOf("MXP", "LIN", "BGY"),
            "rome" to listOf("FCO", "CIA"),
            "mexico city" to listOf("MEX", "NLU"),
        ).flatMap { (city, codes) -> codes.map { it to city } }.toMap()

        private val METRO_CITIES: Set<String> = METRO.values.toSet()
    }
}
