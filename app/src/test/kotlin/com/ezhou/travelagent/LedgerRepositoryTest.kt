package com.ezhou.travelagent

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import ledger.Actions
import ledger.Ledger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LedgerRepositoryTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var file: File

    @Before fun chooseFile() {
        file = File(folder.root, LedgerRepository.FILE_NAME)
    }

    private fun Ledger.names() = trips.map { it.name }

    @Test fun `an edit survives a restart`() = runBlocking {
        LedgerRepository(file).update { Actions.createTrip(it, "Lisbon") }

        assertEquals(listOf("Lisbon"), LedgerRepository(file).state.value.names())
    }

    @Test fun `edits made at the same time are all kept`() {
        val repository = LedgerRepository(file)
        val names = (1..40).map { "Trip $it" }

        runBlocking(Dispatchers.Default) {
            names.forEach { name -> launch { repository.update { Actions.createTrip(it, name) } } }
        }

        assertEquals(names.toSet(), repository.state.value.names().toSet())
        assertEquals(names.toSet(), LedgerRepository(file).state.value.names().toSet())
    }

    @Test fun `an unreadable ledger is reported and left as it was, never read as empty`() {
        file.writeText("{ not a ledger")

        assertThrows(Exception::class.java) { LedgerRepository(file) }

        assertEquals("{ not a ledger", file.readText())
    }

    @Test fun `an edit that fails changes neither the screen nor the file`() {
        val repository = LedgerRepository(file)
        runBlocking { repository.update { Actions.createTrip(it, "Lisbon") } }
        val stored = file.readText()

        assertThrows(IllegalStateException::class.java) {
            runBlocking { repository.update { error("edit failed") } }
        }

        assertEquals(listOf("Lisbon"), repository.state.value.names())
        assertEquals(stored, file.readText())
    }

    @Test fun `a save cut off by a crash falls back to the last whole ledger`() {
        runBlocking { LedgerRepository(file).update { Actions.createTrip(it, "Lisbon") } }
        File(file.path + ".new").writeText("{ half a led")

        assertEquals(listOf("Lisbon"), LedgerRepository(file).state.value.names())
    }
}
