package ledger

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WallTimeTest {

    @Test
    fun `a datetime survives a render and read-back`() {
        val rendered = WallTime.parse("2026-11-03T11:20")!!.render()
        assertEquals("2026-11-03T11:20", rendered)
        assertEquals(Precision.DATETIME, WallTime.parse(rendered)!!.precision)
    }

    @Test
    fun `a date stays a date rather than becoming midnight`() {
        val checkIn = WallTime.parse("2026-11-03")!!
        assertEquals(Precision.DATE, checkIn.precision)
        assertEquals("2026-11-03", checkIn.render())
    }

    @Test
    fun `an empty or unreadable cell reads as unset`() {
        assertNull(WallTime.parse(null))
        assertNull(WallTime.parse("  "))
        assertNull(WallTime.parse("3 Nov 2026"))
        assertNull(WallTime.parse("46000"))
    }
}
