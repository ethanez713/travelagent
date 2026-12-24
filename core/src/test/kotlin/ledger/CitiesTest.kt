package ledger

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CitiesTest {
    private val cities = Cities(PlaceDirectory.airports, listOf("New York"))

    @Test
    fun `new york codes and names are home`() {
        assertTrue(cities.isHome("New York Kennedy (JFK)"))
        assertTrue(cities.isHome("EWR"))
        assertTrue(cities.isHome("New York, NY"))
        assertTrue(cities.isHome("NYP"))
    }

    @Test
    fun `a station name keeps the city ahead of the comma and dash`() {
        assertEquals("new york", cities.cityOf("New York, NY - Moynihan Train Hall"))
    }

    @Test
    fun `an airport outside the metro table uses its city up to the slash`() {
        assertEquals("cincinnati", cities.cityOf("Cincinnati (CVG)"))
    }

    @Test
    fun `a name that opens with a city and says more is that city`() {
        assertTrue(cities.isHome("New York City"))
        assertTrue(cities.isHome("New York Penn Station"))
        assertEquals("porto", cities.cityOf("Porto Campanha"))
        assertEquals(cities.cityOf("OPO"), cities.cityOf("Porto Campanha"))
        assertEquals("new york", cities.cityOf("New York Penn Station"))
    }

    @Test
    fun `the longest leading city wins, and another spelling of a city is a leading name`() {
        assertEquals("san jose del cabo", cities.cityOf("San Jose del Cabo"))
        assertEquals("lisbon", cities.cityOf("Lisboa Santa Apolonia"))
    }

    @Test
    fun `Firenze, Florence, FLR and a station name are one city`() {
        val city = cities.cityOf("FLR")
        assertEquals("florence", city)
        assertEquals(city, cities.cityOf("Firenze"))
        assertEquals(city, cities.cityOf("Florence"))
        assertEquals(city, cities.cityOf("Firenze S.M.N."))
        assertEquals(city, cities.cityOf("Florence Airport, Peretola"))
    }

    @Test
    fun `a parenthetical on a table city is not part of the name`() {
        assertEquals("cologne", cities.cityOf("CGN"))
        assertEquals("cologne", cities.cityOf("Köln"))
        assertEquals("cologne", cities.cityOf("Köln (Cologne)"))
        assertEquals("cologne", cities.cityOf("Cologne"))
        assertEquals("venice", cities.cityOf("VCE"))
        assertEquals("venice", cities.cityOf("Venezia"))
    }

    @Test
    fun `a name you add overrides the built-in spelling of that name`() {
        val custom = Cities(
            PlaceDirectory.airports,
            emptyList(),
            placeAliases = listOf(PlaceAlias("München", "Bavaria")),
        )
        assertEquals("bavaria", custom.cityOf("München"))
        assertEquals("bavaria", custom.cityOf("Munchen"))
        assertEquals("munich", cities.cityOf("München"))
        assertEquals("munich", cities.cityOf("MUC"))
    }

    @Test
    fun `a home entry given by another spelling is that city`() {
        val roma = Cities(PlaceDirectory.airports, listOf("Roma"))
        assertTrue(roma.isHome("FCO"))
        assertTrue(roma.isHome("Rome"))
        assertTrue(roma.isHome("Roma"))
    }

    @Test
    fun `a region member given by another spelling is the region`() {
        val italy = Cities(
            PlaceDirectory.airports,
            emptyList(),
            listOf(Region("Italy", listOf("Roma", "Firenze"))),
        )
        assertEquals("italy", italy.cityOf("FCO"))
        assertEquals("italy", italy.cityOf("FLR"))
        assertEquals("italy", italy.cityOf("Florence"))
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
