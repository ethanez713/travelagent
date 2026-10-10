package ledger

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CitiesTest {
    private val cities = Cities(PlaceDirectory.airports, listOf("Chicago"))

    @Test
    fun `chicago codes and names are home`() {
        assertTrue(cities.isHome("Chicago O'Hare (ORD)"))
        assertTrue(cities.isHome("MDW"))
        assertTrue(cities.isHome("Chicago, IL"))
        assertTrue(cities.isHome("CHI"))
    }

    @Test
    fun `a station name keeps the city ahead of the comma and dash`() {
        assertEquals("new york", cities.cityOf("New York, NY - Moynihan Train Hall"))
    }

    @Test
    fun `an airport outside the metro table uses its city up to the slash`() {
        assertEquals("portland", cities.cityOf("Portland (PDX)"))
    }

    @Test
    fun `a name that opens with a city and says more is that city`() {
        assertTrue(cities.isHome("Chicago IL"))
        assertTrue(cities.isHome("Chicago Union Station"))
        assertEquals("porto", cities.cityOf("Porto Campanha"))
        assertEquals(cities.cityOf("OPO"), cities.cityOf("Porto Campanha"))
        assertEquals("new york", cities.cityOf("New York Penn Station"))
    }

    @Test
    fun `the longest leading city wins, and a name that opens with none stays as written`() {
        assertEquals("san jose del cabo", cities.cityOf("San Jose del Cabo"))
        assertEquals("lisboa santa apolonia", cities.cityOf("Lisboa Santa Apolonia"))
    }

    @Test
    fun `an unknown bare code is not a city`() {
        assertNull(cities.cityOf("XQZ"))
    }

    @Test
    fun `an airport name without a code uses the table city`() {
        assertEquals("denver", cities.cityOf("Denver International Airport"))
        assertEquals("chicago", cities.cityOf("Chicago Midway International Airport"))
    }

    @Test
    fun `every place in a region, by code or by name, is the region`() {
        val withRegion = Cities(PlaceDirectory.airports, listOf("Chicago"),
            listOf(Region("Pacific Northwest", listOf("SEA", "PDX", "PAE"))))
        assertEquals("pacific northwest", withRegion.cityOf("Portland, OR"))
        assertEquals("pacific northwest", withRegion.cityOf("PAE"))
        assertEquals("new york", withRegion.cityOf("LGA"))
    }
}
