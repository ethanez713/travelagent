package google

import ledger.PlaceDirectory
import ledger.PlacesTab
import ledger.ProviderDirectory
import ledger.ProvidersTab
import ledger.ParseConfidence
import ledger.Reservation
import ledger.ReservationsTab
import ledger.TriageState
import ledger.Trip
import ledger.TripsTab

data class LedgerHandle(
    val spreadsheetId: String,
    val url: String,
    val folderId: String,
    val created: Boolean,
)

private val SHADES = listOf(
    ParseConfidence.CONFIRMED to Triple(0.85, 0.94, 0.83),
    ParseConfidence.REVIEW to Triple(1.00, 0.95, 0.80),
    ParseConfidence.UNPARSED to Triple(0.93, 0.93, 0.93),
)

/**
 * One spreadsheet, four tabs, two writers that never touch the same one.
 *
 * You own `Trips` — its name, dates and the `travel_handled` override — and the reference tabs
 * `Providers` and `Places`, seeded once and read from then on. The tool owns `Reservations` and
 * writes nothing else. That disjointness is what lets this ship with no outbox, no
 * `remote_snapshot` and no merge (SPEC.md §07 Phase 1), and it is also why rewriting the whole
 * `Reservations` block is safe here and will not be from Phase 4 on.
 */
class LedgerSheet(
    private val sheets: SheetsApi,
    private val drive: DriveApi,
    private val folderName: String = "Trip Ledger",
    private val ledgerName: String = "Ledger",
) {

    /** Open a spreadsheet this client already has access to. Never creates. */
    suspend fun open(spreadsheetId: String): LedgerHandle {
        val spreadsheet = sheets.get(spreadsheetId)
        bringUpToDate(spreadsheet)
        val file = drive.getFile(spreadsheetId)
        return LedgerHandle(
            spreadsheetId = spreadsheet.spreadsheetId ?: spreadsheetId,
            url = spreadsheet.spreadsheetUrl.orEmpty(),
            folderId = file.parents?.firstOrNull().orEmpty(),
            created = false,
        )
    }

    suspend fun openOrCreate(): LedgerHandle {
        val folderId = findFolder() ?: createFolder()
        val existing = findLedger(folderId)
        return if (existing != null) {
            val spreadsheet = sheets.get(existing)
            bringUpToDate(spreadsheet)
            LedgerHandle(existing, spreadsheet.spreadsheetUrl.orEmpty(), folderId, created = false)
        } else {
            createLedger(folderId)
        }
    }

    /**
     * The built-ins, with the tab's own rows layered over them. A ledger created before this tab
     * existed gains it on open rather than at the next hand rebuild, because ingest keys on what
     * it resolves and a missing tab would key the same vendor two ways for one run.
     */
    suspend fun readProviders(handle: LedgerHandle): ProviderDirectory =
        ProviderDirectory.builtIn.mergedWith(
            ProvidersTab.read(read(handle, ProvidersTab.TITLE, ProvidersTab.headers.size))
        )

    /**
     * The airport table with the tab's own rows layered over it — which is also how a station,
     * a hotel or a city gets an id, since the asset covers airports only (tools/places).
     */
    suspend fun readPlaces(handle: LedgerHandle): PlaceDirectory =
        PlaceDirectory.airports.mergedWith(
            PlacesTab.read(read(handle, PlacesTab.TITLE, PlacesTab.headers.size))
        )

    suspend fun readTrips(handle: LedgerHandle): List<Trip> =
        TripsTab.read(read(handle, TripsTab.TITLE, TripsTab.headers.size))

    suspend fun readReservations(handle: LedgerHandle): List<Reservation> =
        ReservationsTab.read(read(handle, ReservationsTab.TITLE, ReservationsTab.headers.size))

    /**
     * Rewrites the whole data block. When the new set is shorter than the old one the tail is
     * overwritten with blanks rather than cleared, so a failure between two calls cannot leave
     * the tab empty.
     */
    suspend fun writeReservations(
        handle: LedgerHandle,
        reservations: List<Reservation>,
        previousRowCount: Int,
    ): Int {
        val columns = ReservationsTab.headers.size
        val blank = List(columns) { "" }
        // The header row is rewritten with the data because the tool owns this tab outright.
        // Adding a column otherwise leaves the sheet writing values under a header that is one
        // short, which reads back as a silently shifted row rather than as an error.
        val rows = listOf(ReservationsTab.headers) +
            reservations.map(ReservationsTab::toRow) +
            List((previousRowCount - reservations.size).coerceAtLeast(0)) { blank }

        val range = A1.range(ReservationsTab.TITLE, firstRow = 1, lastRow = rows.size, columns = columns)
        return sheets.batchUpdateValues(
            handle.spreadsheetId,
            BatchUpdateValuesRequest("RAW", listOf(ValueRange.of(range, rows))),
        ).totalUpdatedCells
    }

    private suspend fun read(handle: LedgerHandle, tab: String, columns: Int): List<List<String>> {
        val range = A1.range(tab, firstRow = 1, lastRow = null, columns = columns)
        return sheets.batchGetValues(handle.spreadsheetId, listOf(range))
            .valueRanges.firstOrNull()?.rows.orEmpty()
    }

    // --- creation -----------------------------------------------------------------------------

    private suspend fun findFolder(): String? = drive.listFiles(
        "name = '$folderName' and mimeType = '${DriveApi.FOLDER_MIME_TYPE}' and trashed = false"
    ).files.firstOrNull()?.id

    private suspend fun createFolder(): String = checkNotNull(
        drive.createFile(DriveFile(name = folderName, mimeType = DriveApi.FOLDER_MIME_TYPE)).id
    ) { "Drive created a folder with no id" }

    private suspend fun findLedger(folderId: String): String? = drive.listFiles(
        "name = '$ledgerName' and '$folderId' in parents and trashed = false"
    ).files.firstOrNull()?.id

    private suspend fun createLedger(folderId: String): LedgerHandle {
        val created = sheets.create(
            Spreadsheet(
                properties = SpreadsheetProperties(title = ledgerName),
                sheets = listOf(
                    Sheet(SheetProperties(title = TripsTab.TITLE)),
                    Sheet(SheetProperties(title = ReservationsTab.TITLE)),
                    Sheet(SheetProperties(title = ProvidersTab.TITLE)),
                    Sheet(SheetProperties(title = PlacesTab.TITLE)),
                ),
            )
        )
        val spreadsheetId = checkNotNull(created.spreadsheetId) { "Sheets created a file with no id" }

        format(spreadsheetId, created)
        writeHeaders(spreadsheetId)
        moveIntoFolder(spreadsheetId, folderId)

        return LedgerHandle(spreadsheetId, created.spreadsheetUrl.orEmpty(), folderId, created = true)
    }

    private suspend fun format(spreadsheetId: String, created: Spreadsheet) {
        val trips = checkNotNull(created.sheetId(TripsTab.TITLE)) { "no ${TripsTab.TITLE} tab" }
        val reservations = checkNotNull(created.sheetId(ReservationsTab.TITLE)) {
            "no ${ReservationsTab.TITLE} tab"
        }
        val providers = checkNotNull(created.sheetId(ProvidersTab.TITLE)) {
            "no ${ProvidersTab.TITLE} tab"
        }
        val places = checkNotNull(created.sheetId(PlacesTab.TITLE)) { "no ${PlacesTab.TITLE} tab" }

        val requests = buildList {
            add(SheetRequests.freeze(trips, rows = 1))
            add(SheetRequests.boldHeaderRow(trips, TripsTab.headers.size))
            add(SheetRequests.headerNotes(trips, TripsTab.descriptions))
            listOf(TripsTab.START_DATE, TripsTab.END_DATE).forEach {
                add(SheetRequests.plainTextColumn(trips, TripsTab.headers.indexOf(it)))
            }
            add(SheetRequests.checkboxColumn(trips, TripsTab.headers.indexOf(TripsTab.TRAVEL_HANDLED)))

            add(SheetRequests.freeze(reservations, rows = 1, columns = ReservationsTab.FROZEN_COLUMNS))
            add(SheetRequests.boldHeaderRow(reservations, ReservationsTab.headers.size))
            ReservationsTab.plainTextColumns.forEach {
                add(SheetRequests.plainTextColumn(reservations, ReservationsTab.headers.indexOf(it)))
            }
            addAll(confidenceShading(reservations))

            addAll(providersFormatting(providers))
            addAll(placesFormatting(places))
        }
        sheets.batchUpdate(spreadsheetId, SheetRequests.batch(requests))
    }

    private suspend fun writeHeaders(spreadsheetId: String) {
        sheets.batchUpdateValues(
            spreadsheetId,
            BatchUpdateValuesRequest(
                valueInputOption = "RAW",
                data = listOf(
                    ValueRange.of(
                        A1.range(TripsTab.TITLE, 1, 1, TripsTab.headers.size),
                        listOf(TripsTab.headers),
                    ),
                    ValueRange.of(
                        A1.range(ReservationsTab.TITLE, 1, 1, ReservationsTab.headers.size),
                        listOf(ReservationsTab.headers),
                    ),
                    providerSeed(),
                    headerRow(PlacesTab.TITLE, PlacesTab.headers),
                ),
            ),
        )
    }

    /**
     * Untriaged rows only: how a row was derived stops mattering the moment you have ruled on
     * it, and a sheet that stays coloured after you have been through it teaches you to ignore
     * the colour (DATA-MODEL.md §1).
     */
    private fun confidenceShading(sheetId: Int) = SHADES.mapIndexed { index, (confidence, colour) ->
        val (red, green, blue) = colour
        SheetRequests.shadeRows(
            sheetId,
            columns = ReservationsTab.headers.size,
            formula = "=AND(${cell(ReservationsTab.TRIAGE_STATE)}=\"${TriageState.UNTRIAGED.wire}\"," +
                "${cell(ReservationsTab.PARSE_CONFIDENCE)}=\"${confidence.wire}\")",
            red = red, green = green, blue = blue,
            index = index,
        )
    }

    /** Column-absolute, row-relative: the rule is written once against row 2 and shades them all. */
    private fun cell(header: String) = "$" + A1.column(ReservationsTab.headers.indexOf(header)) + "2"

    private fun providersFormatting(sheetId: Int) = listOf(
        SheetRequests.freeze(sheetId, rows = 1),
        SheetRequests.boldHeaderRow(sheetId, ProvidersTab.headers.size),
        SheetRequests.headerNotes(sheetId, ProvidersTab.descriptions),
    )

    private fun placesFormatting(sheetId: Int) = buildList {
        add(SheetRequests.freeze(sheetId, rows = 1))
        add(SheetRequests.boldHeaderRow(sheetId, PlacesTab.headers.size))
        add(SheetRequests.headerNotes(sheetId, PlacesTab.descriptions))
        PlacesTab.plainTextColumns.forEach {
            add(SheetRequests.plainTextColumn(sheetId, PlacesTab.headers.indexOf(it)))
        }
        add(SheetRequests.checkboxColumn(sheetId, PlacesTab.headers.indexOf(PlacesTab.VERIFIED)))
    }

    private fun headerRow(tab: String, headers: List<String>) =
        ValueRange.of(A1.range(tab, 1, 1, headers.size), listOf(headers))

    private fun providerSeed(): ValueRange {
        val rows = listOf(ProvidersTab.headers) + ProviderDirectory.BUILT_IN.map(ProvidersTab::toRow)
        return ValueRange.of(
            A1.range(ProvidersTab.TITLE, 1, rows.size, ProvidersTab.headers.size),
            rows,
        )
    }

    /**
     * Everything creation sets up, applied to a ledger that predates it — reference tabs and the
     * confidence shading. A missing tab would key one vendor two ways or leave a whole run's
     * timezones empty, and shading that only ever reached new ledgers would never reach the one
     * ledger there is.
     */
    private suspend fun bringUpToDate(spreadsheet: Spreadsheet) {
        val spreadsheetId = checkNotNull(spreadsheet.spreadsheetId) { "no spreadsheet id" }
        addTabs(spreadsheetId, spreadsheet)
        addShading(spreadsheetId, spreadsheet)
    }

    private suspend fun addTabs(spreadsheetId: String, spreadsheet: Spreadsheet) {
        val missing = listOf(ProvidersTab.TITLE, PlacesTab.TITLE)
            .filter { spreadsheet.sheetId(it) == null }
        if (missing.isEmpty()) return

        sheets.batchUpdate(spreadsheetId, SheetRequests.batch(missing.map(SheetRequests::addSheet)))

        val added = sheets.get(spreadsheetId)
        val formatting = missing.flatMap { title ->
            val sheetId = checkNotNull(added.sheetId(title)) { "$title was added and did not come back" }
            if (title == ProvidersTab.TITLE) providersFormatting(sheetId) else placesFormatting(sheetId)
        }
        sheets.batchUpdate(spreadsheetId, SheetRequests.batch(formatting))

        val values = missing.map { title ->
            if (title == ProvidersTab.TITLE) providerSeed()
            else headerRow(PlacesTab.TITLE, PlacesTab.headers)
        }
        sheets.batchUpdateValues(
            spreadsheetId,
            BatchUpdateValuesRequest(valueInputOption = "RAW", data = values),
        )
    }

    /**
     * Only when the tab carries no rule at all. Conditional formats are a list the API appends
     * to, so re-adding on every open would stack a duplicate set each time — and a rule you
     * deleted on purpose must stay deleted.
     */
    private suspend fun addShading(spreadsheetId: String, spreadsheet: Spreadsheet) {
        if (spreadsheet.hasConditionalFormats(ReservationsTab.TITLE)) return
        val sheetId = spreadsheet.sheetId(ReservationsTab.TITLE) ?: return
        sheets.batchUpdate(spreadsheetId, SheetRequests.batch(confidenceShading(sheetId)))
    }

    private suspend fun moveIntoFolder(spreadsheetId: String, folderId: String) {
        val parents = drive.getFile(spreadsheetId, fields = "id,parents").parents.orEmpty()
        drive.moveFile(spreadsheetId, addParents = folderId, removeParents = parents.joinToString(","))
    }
}
