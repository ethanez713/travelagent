package com.ezhou.travelagent

import android.content.Context
import android.util.AtomicFile
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ledger.Ledger
import ledger.LedgerCodec

/**
 * The phone's system of record (docs/SPEC.md, Architecture). One instance per process, so the
 * scan job and the screens serialise on the same lock and see the same state.
 */
class LedgerRepository private constructor(file: File) {

    private val atomic = AtomicFile(file)
    private val mutex = Mutex()
    private val current = MutableStateFlow(read(file))

    val state: StateFlow<Ledger> = current

    /** Persists before it publishes, so nothing on screen is ever ahead of the disk. */
    suspend fun update(transform: (Ledger) -> Ledger): Ledger = mutex.withLock {
        val next = transform(current.value)
        withContext(Dispatchers.IO) { write(next) }
        current.value = next
        next
    }

    private fun write(ledger: Ledger) {
        val out = atomic.startWrite()
        try {
            out.write(LedgerCodec.encode(ledger).toByteArray(Charsets.UTF_8))
            atomic.finishWrite(out)
        } catch (failure: Exception) {
            atomic.failWrite(out)
            throw failure
        }
    }

    /**
     * An absent file is a new ledger. An unreadable one throws rather than reading as empty,
     * because the next write would then replace the user's trips with nothing.
     */
    private fun read(file: File): Ledger =
        if (!file.exists()) Ledger() else LedgerCodec.decode(atomic.readFully().toString(Charsets.UTF_8))

    companion object {
        const val FILE_NAME = "ledger.json"

        @Volatile private var instance: LedgerRepository? = null

        fun get(context: Context): LedgerRepository = instance ?: synchronized(this) {
            instance ?: LedgerRepository(File(context.applicationContext.filesDir, FILE_NAME))
                .also { instance = it }
        }
    }
}
