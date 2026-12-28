package ledger

import java.util.Locale

/**
 * City identity for checklist and clustering (docs/SPEC.md "Places compare by city").
 * A metro code resolves to its metro rather than the airport table's municipality, because
 * Newark is not "not New York".
 */
class Cities(
    val places: PlaceDirectory,
    home: List<String>,
    regions: List<Region> = emptyList(),
    placeAliases: List<PlaceAlias> = emptyList(),
) {
    val home: List<String> = home.map { it.trim() }.filter { it.isNotEmpty() }

    /**
     * Built-in spellings, then the user's, so a user's spelling of the same name wins.
     * Above [regionOf]: that map's initialiser calls [placeCity], which reads this.
     */
    private val aliasOf: Map<String, String> = buildMap {
        putAll(PlaceDirectory.cityAliases)
        for (alias in placeAliases) {
            val key = spelling(alias.name) ?: continue
            val city = spelling(alias.city) ?: continue
            put(key, city)
        }
    }

    private val aliasedCities: Set<String> = aliasOf.values.toSet()

    private val regionOf: Map<String, String> = regions.flatMap { region ->
        region.places.mapNotNull(::placeCity).map { it to region.name.trim().lowercase(Locale.ROOT) }
    }.toMap()

    /** A place in one of your regions is that region: you move within it without a booking. */
    fun cityOf(name: String?): String? = placeCity(name)?.let { regionOf[it] ?: it }

    /** The city itself, not the region it may be in, titled for a person; null when [name] is no city some airport serves. */
    fun knownCity(name: String?): String? = placeCity(name)
        ?.takeIf { it in METRO_CITIES || (it.length >= SHORTEST_CITY && isCity(it)) }
        ?.let(::titleCity)

    /** The city when [name] is one and says nothing more, so `Porto Rooms` is not Porto. */
    fun exactCity(name: String?): String? =
        name?.let(::spelling)?.takeIf { it in METRO_CITIES || (it.length >= SHORTEST_CITY && isCity(it)) }?.let { knownCity(name) }

    /** [knownCity], or the place as the booking writes it. */
    fun nameOf(place: String?): String? = knownCity(place) ?: shortPlace(place)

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

    private fun normalize(raw: String): String? = spelling(raw)?.let(::leadingCity)

    /**
     * `washington dc` and `porto campanha` name a city and then say more. A metro is taken
     * first, because the airport table also lists `Washington DC` as a city of its own; after
     * that the longest run of leading words that is a city, or another spelling of one, wins,
     * so `san jose del cabo` is not San Jose. A name that opens with neither stays as written.
     */
    private fun leadingCity(text: String): String {
        METRO_CITIES.firstOrNull { text == it || text.startsWith("$it ") }?.let { return it }
        val words = text.split(' ')
        for (count in words.size downTo 1) {
            val head = words.take(count).joinToString(" ")
            if (head.length >= SHORTEST_CITY && isCity(head)) return aliasOf[head] ?: head
        }
        return aliasOf[text] ?: text
    }

    private fun isCity(name: String) = name in places.cityNames || name in aliasOf || name in aliasedCities

    companion object {
        fun of(settings: Settings, places: PlaceDirectory) =
            Cities(places, settings.homePlaces, settings.regions, settings.placeAliases)

        /** The form cities are compared in: lower case, unaccented, without whatever follows the name. */
        internal fun spelling(raw: String): String? {
            val stripped = raw.replace(PARENTHETICAL, " ")
            val comma = stripped.indexOf(',')
            val dash = stripped.indexOf(" - ")
            val cut = listOf(comma, dash).filter { it >= 0 }.minOrNull()
            val head = if (cut == null) stripped else stripped.substring(0, cut)
            val collapsed = unaccented(head.lowercase(Locale.ROOT)).replace(WHITESPACE, " ").trim()
            return collapsed.takeIf { it.isNotEmpty() }
        }

        private val PAREN = Regex("""\(([A-Za-z]{3})\)""")

        /** An administrative note (`FI`, `Cologne`), not part of the city. */
        private val PARENTHETICAL = Regex("""\s*\([^)]*\)\s*""")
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
