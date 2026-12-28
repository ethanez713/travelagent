package com.ezhou.travelagent.ui

import androidx.work.Data
import androidx.work.WorkInfo
import androidx.work.workDataOf
import com.ezhou.travelagent.ScanState
import com.ezhou.travelagent.ScanWorker
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import ledger.ScanNews
import org.junit.Assert.assertEquals
import org.junit.Test

class ScanStatusTest {
    private val finished = ScanNews(
        at = LocalDateTime.of(2026, 3, 4, 17, 5).atZone(ZoneId.systemDefault()).toInstant(),
        reservationIds = listOf("a", "b"),
    )
    private val sameDay = LocalDate.of(2026, 3, 4)

    private fun scan(state: WorkInfo.State, progress: Data = Data.EMPTY, output: Data = Data.EMPTY) =
        WorkInfo(UUID.randomUUID(), state, emptySet(), output, progress)

    private fun line(work: WorkInfo?, news: ScanNews? = finished) = scanStatus(ScanState.of(work), news, sameDay)

    @Test fun `a running scan counts its messages once the total is known`() {
        assertEquals("Reading Gmail", line(scan(WorkInfo.State.RUNNING)))
        val progress = workDataOf(ScanWorker.KEY_FETCHED to 30, ScanWorker.KEY_TOTAL to 100)
        assertEquals("Reading 30 of 100 mails", line(scan(WorkInfo.State.RUNNING, progress)))
        assertEquals("Waiting for network", line(scan(WorkInfo.State.ENQUEUED)))
    }

    @Test fun `a failed scan says why instead of showing the last good one`() {
        val why = workDataOf(ScanWorker.KEY_ERROR to "Reconnect Google: expired", ScanWorker.KEY_REASON to "ACCESS_EXPIRED")
        val failed = scan(WorkInfo.State.FAILED, output = why)
        assertEquals("Reconnect Google: expired", line(failed))
        assertEquals(ScanState.Reason.ACCESS_EXPIRED, (ScanState.of(failed) as ScanState.Failed).why)
        val unexplained = ScanState.of(scan(WorkInfo.State.FAILED))
        assertEquals(ScanState.Failed(ScanState.Reason.OTHER, "Scan failed"), unexplained)
    }

    @Test fun `the last scan stays shown when a later one is stopped or its record is gone`() {
        for (later in listOf(scan(WorkInfo.State.CANCELLED), scan(WorkInfo.State.SUCCEEDED), null)) {
            assertEquals("Scanned Wed 4 Mar, 17:05, 2 new", line(later))
        }
        assertEquals("Scan stopped", line(scan(WorkInfo.State.CANCELLED), news = null))
        assertEquals("Not scanned yet", line(null, news = null))
    }

    @Test fun `the header says a time today and a day after that`() {
        assertEquals("17:05", finished.stamp(sameDay))
        assertEquals("Wed 4 Mar", finished.stamp(sameDay.plusDays(1)))
    }
}
