package google

import kotlin.test.Test
import kotlin.test.assertEquals

class A1Test {

    @Test
    fun `column letters carry past Z`() {
        assertEquals("A", A1.column(0))
        assertEquals("Z", A1.column(25))
        assertEquals("AA", A1.column(26))
        assertEquals("AB", A1.column(27))
        assertEquals("BA", A1.column(52))
    }

    @Test
    fun `an open-ended range omits the last row`() {
        assertEquals("Reservations!A2:W", A1.range("Reservations", 2, null, 23))
    }

    @Test
    fun `a bounded range names both ends`() {
        assertEquals("Trips!A1:E1", A1.range("Trips", 1, 1, 5))
    }
}
