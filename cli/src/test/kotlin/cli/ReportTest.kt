package cli

import kotlinx.coroutines.runBlocking
import scan.FakeMail
import scan.Scanner
import kotlin.test.Test
import kotlin.test.assertTrue

class ReportTest {

    @Test
    fun `the scan summary explains why mail yielded nothing instead of only counting it`() {
        val summary = runBlocking {
            Scanner(FakeMail.ofFixtures("marketing-no-markup.eml")).scan("me@example.com", "q", 10)
        }
        val report = Report.scan(summary)
        assertTrue(report.contains("1 yielded nothing, 0 of them kept"), report)
    }

    @Test
    fun `the report says loudly that a rule has broken`() {
        val summary = runBlocking {
            Scanner(FakeMail.ofFixtures("rail-amtrak-format-changed.eml")).scan("me@x.test", "q", 10)
        }
        val report = Report.scan(summary)
        assertTrue(report.contains("recognised and could not be read"), report)
        assertTrue(report.contains("Amtrak"), report)
    }
}
