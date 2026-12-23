package ledger

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaceDirectoryTest {

    private val airports = PlaceDirectory.airports

    @Test
    fun `the shipped table resolves an airport code to its IANA zone`() {
        assertEquals("Asia/Tokyo", airports.resolve("HND")?.timezone)
        assertEquals("America/Los_Angeles", airports.resolve("SFO")?.timezone)
        assertEquals("Europe/Lisbon", airports.resolve("LIS")?.timezone)
    }

    @Test
    fun `a code stated the way a vendor states it still resolves`() {
        assertEquals("Asia/Tokyo", airports.resolve("Tokyo Narita (NRT)")?.timezone)
        assertEquals("America/Denver", airports.resolve("den")?.timezone)
    }

    @Test
    fun `a three-letter word inside prose is not read as a code`() {
        assertNull(airports.resolve("the station"))
        assertNull(airports.resolve("Chicago, IL - Union Station"))
    }

    @Test
    fun `a name that only differs after a dash still resolves`() {
        val station = PlaceDirectory(listOf(Place("place_union_station", "Chicago, IL")))
        assertEquals("place_union_station", station.resolve("Chicago, IL - Union Station")?.placeId)
    }

    @Test
    fun `the built-in city spellings load as one table of more than a hundred`() {
        val aliases = PlaceDirectory.cityAliases
        assertTrue(aliases.size > 100, "${aliases.size} spellings")
        assertEquals("lisbon", aliases["lisboa"])
        assertEquals("rome", aliases["roma"])
        assertEquals("munich", aliases["munchen"])
        assertEquals("florence", aliases["firenze"])
    }

    @Test
    fun `every shipped row carries a zone, because an empty one would be silently wrong`() {
        assertTrue(airports.places.size > 9_000, "${airports.places.size} airports")
        assertTrue(airports.places.all { !it.timezone.isNullOrBlank() })
    }

    @Test
    fun `no two airports share an id, or one of them takes the other's timezone`() {
        val ids = airports.places.map { it.placeId }
        assertEquals(ids.size, ids.toSet().size, "ids must be unique across the whole table")

        // Three airports are named "Santa Ana Airport" and they are on three continents.
        assertEquals("place_nnb", airports.resolve("NNB")?.placeId)
        assertEquals("Pacific/Guadalcanal", airports.resolve("NNB")?.timezone)
        assertEquals("America/Bogota", airports.resolve("CRC")?.timezone)
    }
}
