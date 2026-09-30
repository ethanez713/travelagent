package google

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** A1 notation. Sheets accepts an open-ended range like `Reservations!A2:W`, meaning "to the end". */
object A1 {
    fun column(index: Int): String {
        var remaining = index
        val letters = StringBuilder()
        do {
            letters.insert(0, 'A' + remaining % 26)
            remaining = remaining / 26 - 1
        } while (remaining >= 0)
        return letters.toString()
    }

    fun range(tab: String, firstRow: Int, lastRow: Int?, columns: Int) =
        "$tab!A$firstRow:${column(columns - 1)}${lastRow ?: ""}"
}

/**
 * The `spreadsheets.batchUpdate` requests that set up a tab once, at creation.
 *
 * Plain-text column formatting is not cosmetic and cannot wait: without it Sheets coerces
 * `2026-11-03` into a locale-formatted serial, and the date overlap that attaches a reservation
 * to a trip then breaks on read-back (SPEC.md §07 Phase 1).
 */
object SheetRequests {

    fun batch(requests: List<JsonObject>) = buildJsonObject {
        putJsonArray("requests") { requests.forEach(::add) }
    }

    fun addSheet(title: String) = request("addSheet") {
        putJsonObject("properties") { put("title", title) }
    }

    fun freeze(sheetId: Int, rows: Int, columns: Int = 0) = request("updateSheetProperties") {
        putJsonObject("properties") {
            put("sheetId", sheetId)
            putJsonObject("gridProperties") {
                put("frozenRowCount", rows)
                if (columns > 0) put("frozenColumnCount", columns)
            }
        }
        put("fields", "gridProperties.frozenRowCount" + if (columns > 0) ",gridProperties.frozenColumnCount" else "")
    }

    fun boldHeaderRow(sheetId: Int, columns: Int) = request("repeatCell") {
        put("range", gridRange(sheetId, 0, 1, 0, columns))
        putJsonObject("cell") {
            putJsonObject("userEnteredFormat") {
                putJsonObject("textFormat") { put("bold", true) }
            }
        }
        put("fields", "userEnteredFormat.textFormat.bold")
    }

    fun plainTextColumn(sheetId: Int, column: Int) = request("repeatCell") {
        put("range", gridRange(sheetId, 1, null, column, column + 1))
        putJsonObject("cell") {
            putJsonObject("userEnteredFormat") {
                putJsonObject("numberFormat") { put("type", "TEXT") }
            }
        }
        put("fields", "userEnteredFormat.numberFormat")
    }

    fun checkboxColumn(sheetId: Int, column: Int) = request("setDataValidation") {
        put("range", gridRange(sheetId, 1, null, column, column + 1))
        putJsonObject("rule") {
            putJsonObject("condition") { put("type", "BOOLEAN") }
            put("showCustomUi", true)
        }
    }

    /**
     * Shades a row by a formula over its own cells. Confidence has to be visible without being
     * clicked, or a confident parse cannot be accepted at a glance or in bulk — and one rule set
     * costs nothing per row, where writing a colour onto each row would (DATA-MODEL.md §1).
     */
    fun shadeRows(
        sheetId: Int,
        columns: Int,
        formula: String,
        red: Double,
        green: Double,
        blue: Double,
        index: Int,
    ) = request("addConditionalFormatRule") {
        put("index", index)
        putJsonObject("rule") {
            putJsonArray("ranges") { add(gridRange(sheetId, 1, null, 0, columns)) }
            putJsonObject("booleanRule") {
                putJsonObject("condition") {
                    put("type", "CUSTOM_FORMULA")
                    putJsonArray("values") {
                        add(buildJsonObject { put("userEnteredValue", formula) })
                    }
                }
                putJsonObject("format") {
                    putJsonObject("backgroundColor") {
                        put("red", red); put("green", green); put("blue", blue)
                    }
                }
            }
        }
    }

    /** Header notes are how a hand-edited tab explains itself without a second header row. */
    fun headerNotes(sheetId: Int, notes: List<String>) = request("updateCells") {
        put("range", gridRange(sheetId, 0, 1, 0, notes.size))
        putJsonArray("rows") {
            add(buildJsonObject {
                putJsonArray("values") {
                    notes.forEach { note -> add(buildJsonObject { put("note", note) }) }
                }
            })
        }
        put("fields", "note")
    }

    private fun gridRange(sheetId: Int, startRow: Int, endRow: Int?, startColumn: Int, endColumn: Int) =
        buildJsonObject {
            put("sheetId", sheetId)
            put("startRowIndex", startRow)
            if (endRow != null) put("endRowIndex", endRow)
            put("startColumnIndex", startColumn)
            put("endColumnIndex", endColumn)
        }

    private fun request(name: String, body: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) =
        buildJsonObject { putJsonObject(name) { body() } }
}
