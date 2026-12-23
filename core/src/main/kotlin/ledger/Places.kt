package ledger

import java.text.Normalizer
import java.util.zip.GZIPInputStream

/** An airport a reservation can name, with the zone its wall times are in. */
data class Place(
    val placeId: String,
    val name: String,
    val airportCode: String? = null,
    val city: String? = null,
    val timezone: String? = null,
)

/**
 * Place identity, so continuity checks compare ids rather than strings — `Denver` against `DEN`
 * against `Denver International` by name invents gaps and misses real ones.
 *
 * Resolution order is **exact airport code, then exact name, then nothing**.
 *
 * The airport table is 9,000-odd rows resolved to IANA zones at build time (tools/places).
 * It is the only timezone source in the project, which is why a resolved place fills a
 * reservation's zone and an unresolved one leaves it empty rather than guessing.
 */
class PlaceDirectory(val places: List<Place>) {

    private val byCode: Map<String, Place> = places
        .mapNotNull { place -> place.airportCode?.uppercase()?.let { it to place } }
        .toMap()

    private val byName: Map<String, Place> = places
        .map { place -> slug(place.name) to place }
        .filterNot { it.first.isEmpty() }
        .toMap()

    private val byId: Map<String, Place> = places.associateBy { it.placeId }

    /** Every city an airport serves, up to any `/`, in the form [Cities] compares. */
    val cityNames: Set<String> by lazy {
        places.mapNotNullTo(HashSet()) { place -> place.city?.substringBefore('/')?.let(Cities::spelling) }
    }

    fun byId(placeId: String?): Place? = placeId?.let(byId::get)

    /** `Tokyo Narita (NRT)`, `SFO`, `New York, NY - Moynihan Train Hall` — whatever a parse read. */
    fun resolve(name: String?): Place? {
        val text = name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        code(text)?.let { byCode[it] }?.let { return it }
        byName[slug(text)]?.let { return it }
        return byName[slug(text.substringBefore(" - "))]
    }

    /**
     * A three-letter code the text states as a code — parenthesised, or the whole string. Any
     * bare three-letter word would match `THE`, `VIA` and a hundred station names.
     */
    private fun code(text: String): String? {
        PARENTHESISED.find(text)?.groupValues?.get(1)?.let { return it.uppercase() }
        return text.takeIf { BARE_CODE.matches(it) }?.uppercase()
    }

    companion object {
        const val PREFIX = "place_"

        private val PARENTHESISED = Regex("""\(([A-Za-z]{3})\)""")
        private val BARE_CODE = Regex("""[A-Za-z]{3}""")

        private const val ASSET = "/places/airports.csv.gz"

        /**
         * Loaded once, lazily: the asset is 242 KiB gzipped and a run that never resolves a
         * place should not pay for it.
         */
        val airports: PlaceDirectory by lazy { PlaceDirectory(readAirports()) }

        private const val ALIASES = "/places/city-aliases.csv"

        /** Once per process: every city comparison would otherwise re-read the asset. */
        val cityAliases: Map<String, String> by lazy { readCityAliases() }

        private fun readCityAliases(): Map<String, String> {
            val stream = PlaceDirectory::class.java.getResourceAsStream(ALIASES)
                ?: error("$ALIASES is missing — regenerate it with tools/places")
            return stream.bufferedReader().useLines { lines ->
                lines.drop(1).mapNotNull(::cityAlias).toMap()
            }
        }

        private fun cityAlias(line: String): Pair<String, String>? {
            val fields = csv(line)
            if (fields.size < 2) return null
            val alias = fields[0].trim()
            val city = fields[1].trim()
            if (alias.isEmpty() || city.isEmpty()) return null
            return alias to city
        }

        private fun readAirports(): List<Place> {
            val stream = PlaceDirectory::class.java.getResourceAsStream(ASSET)
                ?: error("$ASSET is missing — regenerate it with tools/places")
            return GZIPInputStream(stream).bufferedReader().useLines { lines ->
                lines.drop(1).mapNotNull(::airport).toList()
            }
        }

        private fun airport(line: String): Place? {
            val f = csv(line)
            if (f.size < 7) return null
            val iata = f[0].trim().uppercase().takeIf { it.length == 3 } ?: return null
            return Place(
                // The code, not the name: 53 of the 9,055 airports share a name with another
                // ("Santa Ana Airport" is three), and an id derived from the name silently
                // resolves two of them to the third's timezone.
                placeId = PREFIX + slug(iata),
                name = f[1],
                airportCode = iata,
                city = f[2].takeIf { it.isNotBlank() },
                timezone = f[6].takeIf { it.isNotBlank() },
            )
        }

        internal fun csv(line: String): List<String> {
            val fields = mutableListOf<String>()
            val current = StringBuilder()
            var quoted = false
            var index = 0
            while (index < line.length) {
                val c = line[index]
                when {
                    quoted && c == '"' && line.getOrNull(index + 1) == '"' -> { current.append('"'); index++ }
                    c == '"' -> quoted = !quoted
                    c == ',' && !quoted -> { fields += current.toString(); current.clear() }
                    else -> current.append(c)
                }
                index++
            }
            fields += current.toString()
            return fields
        }
    }
}

/** `San José` and `San Jose` are one city, whichever a vendor or a keyboard produced. */
internal fun unaccented(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(COMBINING_MARKS, "")

private val COMBINING_MARKS = Regex("""\p{M}+""")
