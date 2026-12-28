package com.ezhou.travelagent

import androidx.work.WorkInfo

/** What the last or current scan is doing, apart from how it is run. */
sealed interface ScanState {
    data object Idle : ScanState
    data object Stopped : ScanState
    data object WaitingForNetwork : ScanState

    /** [total] is 0 until Gmail has been asked. */
    data class Running(val fetched: Int, val total: Int) : ScanState

    data class Failed(val why: Reason, val message: String) : ScanState

    enum class Reason { NOT_CONNECTED, ACCESS_EXPIRED, OFFLINE, SOME_UNFETCHED, OTHER }

    val isRunning: Boolean get() = this is Running || this == WaitingForNetwork

    companion object {
        fun of(work: WorkInfo?): ScanState = when (work?.state) {
            WorkInfo.State.ENQUEUED -> WaitingForNetwork
            WorkInfo.State.RUNNING -> Running(
                work.progress.getInt(ScanWorker.KEY_FETCHED, 0),
                work.progress.getInt(ScanWorker.KEY_TOTAL, 0),
            )
            WorkInfo.State.FAILED -> Failed(
                Reason.entries.firstOrNull { it.name == work.outputData.getString(ScanWorker.KEY_REASON) } ?: Reason.OTHER,
                work.outputData.getString(ScanWorker.KEY_ERROR) ?: "Scan failed",
            )
            WorkInfo.State.CANCELLED -> Stopped
            WorkInfo.State.SUCCEEDED, WorkInfo.State.BLOCKED, null -> Idle
        }
    }
}
