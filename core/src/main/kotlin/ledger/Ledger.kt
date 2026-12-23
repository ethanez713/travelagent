@file:UseSerializers(InstantSerializer::class)

package ledger

import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class Filing { INBOX, FILED, BACKGROUND, NOT_MINE }

@Serializable
enum class EditableField { TITLE, TYPE, STATUS, START, END, FROM, TO, CONFIRMATION, PROVIDER }

@Serializable
enum class ChecklistItem { GETTING_THERE, GETTING_BACK, BEDS, CONNECTIONS, GETTING_AROUND }

@Serializable
data class Mark(
    val kind: Kind,
    val note: String? = null,
    /**
     * Nights (ISO dates) or connection breaks this mark settles.
     * Empty settles the whole item: a mark written before this list existed, and every mark on
     * getting there, getting back, and getting around.
     */
    val covers: List<String> = emptyList(),
) {
    @Serializable
    enum class Kind { NOT_NEEDED, HANDLED }
}

@Serializable
data class CustomItem(val id: String, val label: String, val done: Boolean = false)

@Serializable
data class UnreadMail(
    val messageKey: String,
    val subject: String,
    val senderDomain: String?,
    val receivedAt: Instant,
    val link: String,
    val state: State = State.NEW,
    /** You applied the Trip Ledger label. Ignored senders and non-travel senders do not hide it. */
    val flagged: Boolean = false,
) {
    @Serializable
    enum class State { NEW, DISMISSED, ENTERED }
}

@Serializable
data class Settings(
    val homePlaces: List<String> = emptyList(),
    val regions: List<Region> = emptyList(),
    val placeAliases: List<PlaceAlias> = emptyList(),
    /** Id of the spreadsheet the app created for export, or null before the first one. */
    val exportSheetId: String? = null,
    val holidays: List<Holiday> = Holiday.builtIns,
)

/** Places you move between without booking anything — codes or city names. */
@Serializable
data class Region(val name: String, val places: List<String>)

/** Another spelling of a city: the name as written, and the city it is. */
@Serializable
data class PlaceAlias(val name: String, val city: String)

/** Reservations the latest absorb minted, and unreadable mail it added. An absorb that added nothing still records [at]. */
@Serializable
data class ScanNews(
    val at: Instant,
    val reservationIds: List<String> = emptyList(),
    val unreadKeys: List<String> = emptyList(),
)

@Serializable
data class Ledger(
    val version: Int = 1,
    val settings: Settings = Settings(),
    val trips: List<Trip> = emptyList(),
    val reservations: List<Reservation> = emptyList(),
    val unread: List<UnreadMail> = emptyList(),
    val ignoredSenders: Set<String> = emptySet(),
    /** "idA|idB", ids sorted. */
    val keptApart: Set<String> = emptySet(),
    val lastScan: ScanNews? = null,
    /** Occurrence keys (`holidayId:year`). */
    val skippedHolidays: Set<String> = emptySet(),
)

fun keptApartKey(a: String, b: String): String = listOf(a, b).sorted().joinToString(KEPT_APART_SEPARATOR)

internal const val KEPT_APART_SEPARATOR = "|"

object LedgerCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun encode(ledger: Ledger): String = json.encodeToString(ledger)

    fun decode(text: String): Ledger = json.decodeFromString(text)
}
