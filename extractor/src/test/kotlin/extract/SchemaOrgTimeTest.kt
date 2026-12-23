package extract

import ledger.Precision
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SchemaOrgTimeTest {

    @Test
    fun `a numeric offset yields a wall time with no zone`() {
        val time = SchemaOrg.parseTime("2026-11-03T11:20:00-08:00")!!
        assertEquals("2026-11-03T11:20", time.render())
        assertNull(time.timezone)
    }

    @Test
    fun `a Z timestamp keeps UTC, which is a zone and not a bare offset`() {
        val time = SchemaOrg.parseTime("2026-11-03T19:20:00Z")!!
        assertEquals("UTC", time.timezone)
        assertEquals("2026-11-03T19:20", time.render())
    }

    @Test
    fun `a zoneless datetime is taken as written`() {
        assertEquals(Precision.DATETIME, SchemaOrg.parseTime("2026-11-03T11:20:00")!!.precision)
        assertEquals("2026-11-03T11:20", SchemaOrg.parseTime("2026-11-03T11:20")!!.render())
    }

    @Test
    fun `a bare date stays a date`() {
        val time = SchemaOrg.parseTime("2026-11-03")!!
        assertEquals(Precision.DATE, time.precision)
        assertEquals("2026-11-03", time.render())
    }

    @Test
    fun `an unreadable value yields nothing rather than a wrong instant`() {
        assertNull(SchemaOrg.parseTime("next Tuesday"))
        assertNull(SchemaOrg.parseTime(""))
    }

    @Test
    fun `an offset without its colon and a space for the T are read`() {
        assertEquals("2026-11-03T11:20", SchemaOrg.parseTime("2026-11-03T11:20:00-0800")!!.render())
        assertEquals("2026-11-04T15:35", SchemaOrg.parseTime("2026-11-04T15:35:00.000+0900")!!.render())
        assertEquals("2026-11-03T11:20", SchemaOrg.parseTime("2026-11-03 11:20")!!.render())
    }
}
