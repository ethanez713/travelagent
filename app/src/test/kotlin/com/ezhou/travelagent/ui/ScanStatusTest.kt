package com.ezhou.travelagent.ui

import androidx.work.Data
import androidx.work.WorkInfo
import androidx.work.workDataOf
import com.ezhou.travelagent.ScanWorker
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import ledger.ScanNews
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanStatusTest {
    private val finished = ScanNews(
        at = LocalDateTime.of(2026, 3, 4, 17, 5).atZone(ZoneId.systemDefault()).toInstant(),
        reservationIds = listOf("a", "b"),
    )

    private fun scan(state: WorkInfo.State, progress: Data = Data.EMPTY, output: Data = Data.EMPTY) =
        WorkInfo(UUID.randomUUID(), state, emptySet(), output, progress)

    @Test fun `a running scan counts its messages once the total is known`() {
        assertEquals("Scanning…", scanStatus(scan(WorkInfo.State.RUNNING), finished))
        val progress = workDataOf(ScanWorker.KEY_FETCHED to 30, ScanWorker.KEY_TOTAL to 100)
        assertEquals("Scanning… 30 of 100 messages", scanStatus(scan(WorkInfo.State.RUNNING, progress), finished))
    }

    @Test fun `a failed scan says why instead of showing the last good one`() {
        val why = workDataOf(ScanWorker.KEY_ERROR to "Reconnect Google: expired")
        assertEquals("Reconnect Google: expired", scanStatus(scan(WorkInfo.State.FAILED, output = why), finished))
        assertEquals("Scan failed", scanStatus(scan(WorkInfo.State.FAILED), finished))
    }

    @Test fun `the last scan stays shown when a later one is stopped or its record is gone`() {
        for (later in listOf(scan(WorkInfo.State.CANCELLED), scan(WorkInfo.State.SUCCEEDED), null)) {
            val line = scanStatus(later, finished)
            assertTrue(line, line.startsWith("Last scan ") && line.endsWith("17:05 · 2 new bookings"))
        }
        assertEquals("Scan stopped", scanStatus(scan(WorkInfo.State.CANCELLED)))
        assertEquals("Not scanned since the app was installed", scanStatus(null))
    }
}
