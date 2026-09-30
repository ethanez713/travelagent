package ledger

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate

/**
 * The Phase 1 tab layout.
 *
 * Row 1 holds canonical header keys and every read maps header name to column index, so
 * reordering or inserting a column by hand is safe and a renamed required header is reported
 * rather than written into by position (DATA-MODEL.md §1 "Column addressing").
 *
 * Two writers that never touch the same tab: you own `Trips` and `Providers`, the tool owns
 * `Reservations`. That disjointness is what lets this ship with no outbox, no `remote_snapshot`
 * and no merge (SPEC.md §07 Phase 1) — it is a rule, not an assumption.
 */
class MissingHeaders(val tab: String, val headers: List<String>) :
    IllegalStateException("$tab is missing required column(s): ${headers.joinToString(", ")}")

object Header {
    /** Maps canonical header key to column index, so column order in the sheet is free. */
    fun index(tab: String, row: List<String>, required: List<String>): Map<String, Int> {
        val found = row.withIndex().associate { (i, name) -> name.trim() to i }
        val missing = required.filterNot { it in found }
        if (missing.isNotEmpty()) throw MissingHeaders(tab, missing)
        return found
    }
}

private fun List<String>.cell(index: Map<String, Int>, key: String): String? =
    index[key]?.let { getOrNull(it) }?.trim()?.takeIf { it.isNotEmpty() }

private fun bool(cell: String?) = cell?.equals("TRUE", ignoreCase = true) == true

object TripsTab {
    const val TITLE = "Trips"

    const val NAME = "name"
    const val START_DATE = "start_date"
    const val END_DATE = "end_date"
    const val TRAVEL_HANDLED = "travel_handled"
    const val NOTES = "notes"

    val headers = listOf(NAME, START_DATE, END_DATE, TRAVEL_HANDLED, NOTES)

    val descriptions = listOf(
        "Trip name, e.g. 2026-11 Tokyo",
        "YYYY-MM-DD",
        "YYYY-MM-DD",
        "TRUE if travel is handled and needs no check",
        "Anything you like; the tool never reads this",
    )

    fun read(rows: List<List<String>>): List<Trip> {
        if (rows.isEmpty()) return emptyList()
        val index = Header.index(TITLE, rows.first(), listOf(NAME, START_DATE, END_DATE))
        return rows.drop(1).mapNotNull { row ->
            val name = row.cell(index, NAME) ?: return@mapNotNull null
            Trip(
                name = name,
                startDate = row.cell(index, START_DATE)?.let(::date),
                endDate = row.cell(index, END_DATE)?.let(::date),
                travelHandled = bool(row.cell(index, TRAVEL_HANDLED)),
                notes = row.cell(index, NOTES),
            )
        }
    }

    private fun date(cell: String) = runCatching { LocalDate.parse(cell) }.getOrNull()
}

object ReservationsTab {
    const val TITLE = "Reservations"

    const val RESERVATION_ID = "reservation_id"
    const val NATURAL_KEYS = "natural_keys"
    const val TRIP_NAME = "trip_name"
    const val TYPE = "type"
    const val TITLE_COLUMN = "title"
    const val START_LOCAL = "start_local"
    const val START_TIMEZONE = "start_timezone"
    const val START_PRECISION = "start_precision"
    const val END_LOCAL = "end_local"
    const val END_TIMEZONE = "end_timezone"
    const val END_PRECISION = "end_precision"
    const val FROM_NAME = "from_name"
    const val TO_NAME = "to_name"
    const val FROM_PLACE_ID = "from_place_id"
    const val TO_PLACE_ID = "to_place_id"
    const val BOOKING_STATUS = "booking_status"
    const val TRIAGE_STATE = "triage_state"
    const val PROVIDER_ID = "provider_id"
    const val PROVIDER = "provider"
    const val CONFIRMATION = "confirmation"
    const val TRAVELERS = "travelers"
    const val CARRIER_CODE = "carrier_code"
    const val SERVICE_NUMBER = "service_number"
    const val PARSE_CONFIDENCE = "parse_confidence"
    const val SOURCE_ACCOUNT = "source_account"
    const val SOURCE_SENDER = "source_sender"
    const val SOURCE_MESSAGE_ID = "source_message_id"
    const val SOURCE_RECEIVED_AT = "source_received_at"
    const val SOURCE_LINK = "source_link"

    val headers = listOf(
        RESERVATION_ID, TRIP_NAME, TYPE, TITLE_COLUMN,
        START_LOCAL, START_TIMEZONE, START_PRECISION,
        END_LOCAL, END_TIMEZONE, END_PRECISION,
        FROM_NAME, TO_NAME, BOOKING_STATUS, TRIAGE_STATE,
        PROVIDER_ID, PROVIDER, FROM_PLACE_ID, TO_PLACE_ID,
        CONFIRMATION, TRAVELERS, CARRIER_CODE, SERVICE_NUMBER,
        PARSE_CONFIDENCE, NATURAL_KEYS,
        SOURCE_ACCOUNT, SOURCE_SENDER, SOURCE_MESSAGE_ID, SOURCE_RECEIVED_AT, SOURCE_LINK,
    )

    /** Columns whose contents Sheets would otherwise coerce into locale-formatted serials. */
    val plainTextColumns = listOf(
        RESERVATION_ID, NATURAL_KEYS, START_LOCAL, END_LOCAL, CONFIRMATION, SERVICE_NUMBER,
        SOURCE_RECEIVED_AT,
    )

    /** Frozen at-a-glance block: through `triage_state`. */
    const val FROZEN_COLUMNS = 14

    fun toRow(r: Reservation): List<String> = headers.map { header ->
        when (header) {
            RESERVATION_ID -> r.reservationId
            NATURAL_KEYS -> Json.encodeToString(r.naturalKeys)
            TRIP_NAME -> r.tripName
            TYPE -> r.type.wire
            TITLE_COLUMN -> r.title
            START_LOCAL -> r.start?.render()
            START_TIMEZONE -> r.start?.timezone
            START_PRECISION -> r.start?.precision?.wire
            END_LOCAL -> r.end?.render()
            END_TIMEZONE -> r.end?.timezone
            END_PRECISION -> r.end?.precision?.wire
            FROM_NAME -> r.parsed.fromName
            TO_NAME -> r.parsed.toName
            BOOKING_STATUS -> r.bookingStatus.wire
            TRIAGE_STATE -> r.triageState.wire
            PROVIDER_ID -> r.providerId
            PROVIDER -> r.parsed.provider
            FROM_PLACE_ID -> r.fromPlaceId
            TO_PLACE_ID -> r.toPlaceId
            CONFIRMATION -> r.parsed.confirmation
            TRAVELERS -> r.parsed.travelers.joinToString(";").ifEmpty { null }
            CARRIER_CODE -> r.parsed.carrierCode
            SERVICE_NUMBER -> r.parsed.serviceNumber
            PARSE_CONFIDENCE -> r.parsed.parseConfidence.wire
            SOURCE_ACCOUNT -> r.origin?.accountEmail
            SOURCE_SENDER -> r.origin?.senderDomain
            SOURCE_MESSAGE_ID -> r.origin?.messageId
            SOURCE_RECEIVED_AT -> r.origin?.receivedAt?.toString()
            SOURCE_LINK -> r.origin?.link
            else -> null
        }.orEmpty()
    }

    fun read(rows: List<List<String>>): List<Reservation> {
        if (rows.isEmpty()) return emptyList()
        val index = Header.index(TITLE, rows.first(), listOf(TYPE, BOOKING_STATUS))
        return rows.drop(1).mapNotNull { row -> fromRow(index, row) }
    }

    private fun fromRow(index: Map<String, Int>, row: List<String>): Reservation? {
        val keys = keysOf(index, row).ifEmpty { return null }
        val type = row.cell(index, TYPE)?.let { runCatching { ReservationType.of(it) }.getOrNull() }
            ?: return null
        val status = row.cell(index, BOOKING_STATUS)?.let { runCatching { BookingStatus.of(it) }.getOrNull() }
            ?: BookingStatus.CONFIRMED
        val confidence = row.cell(index, PARSE_CONFIDENCE)
            ?.let { runCatching { ParseConfidence.of(it) }.getOrNull() } ?: ParseConfidence.REVIEW

        val parsed = ParsedReservation(
            type = type,
            bookingStatus = status,
            title = row.cell(index, TITLE_COLUMN).orEmpty(),
            provider = row.cell(index, PROVIDER),
            carrierCode = row.cell(index, CARRIER_CODE),
            serviceNumber = row.cell(index, SERVICE_NUMBER),
            confirmation = row.cell(index, CONFIRMATION),
            start = WallTime.parse(row.cell(index, START_LOCAL), row.cell(index, START_TIMEZONE)),
            end = WallTime.parse(row.cell(index, END_LOCAL), row.cell(index, END_TIMEZONE)),
            fromName = row.cell(index, FROM_NAME),
            toName = row.cell(index, TO_NAME),
            travelers = row.cell(index, TRAVELERS)?.split(";")?.filter { it.isNotBlank() }.orEmpty(),
            parseConfidence = confidence,
        )

        val account = row.cell(index, SOURCE_ACCOUNT)
        val messageId = row.cell(index, SOURCE_MESSAGE_ID)
        val origin = if (account != null && messageId != null) MessageOrigin(
            accountEmail = account,
            messageId = messageId,
            receivedAt = row.cell(index, SOURCE_RECEIVED_AT)
                ?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: Instant.EPOCH,
            senderDomain = row.cell(index, SOURCE_SENDER),
        ) else null

        val triage = row.cell(index, TRIAGE_STATE)
            ?.let { runCatching { TriageState.of(it) }.getOrNull() } ?: TriageState.UNTRIAGED

        val providerId = row.cell(index, PROVIDER_ID)
        return Reservation(
            reservationId = row.cell(index, RESERVATION_ID)
                ?: Ulid.reservationId(origin?.receivedAt ?: Instant.EPOCH),
            // The key the row was written with, **and** the key its own columns imply now. A
            // change to key derivation — this tab gaining `provider_id` was one — otherwise
            // leaves every existing row unmatchable, so the next scan writes a second copy of
            // it rather than updating it. A row answering to both is what makes re-keying an
            // update, which is the whole reason identity is a ULID (SPEC.md §03).
            naturalKeys = (keys + recomputed(parsed, providerId, origin)).distinct(),
            parsed = parsed,
            origin = origin,
            providerId = providerId,
            fromPlaceId = row.cell(index, FROM_PLACE_ID),
            toPlaceId = row.cell(index, TO_PLACE_ID),
            tripName = row.cell(index, TRIP_NAME),
            triageState = triage,
        )
    }

    /**
     * What this row would key on if it were parsed today. A row identified only by its message
     * gets that key too, so a change to how message keys are built re-keys it in place rather
     * than leaving the next scan to write a second copy beside it.
     */
    private fun recomputed(
        parsed: ParsedReservation,
        providerId: String?,
        origin: MessageOrigin?,
    ): List<String> = NaturalKey.of(parsed, providerId).ifEmpty {
        listOfNotNull(origin?.let { NaturalKey.forMessage(it.accountEmail, it.messageId) })
    }

    /**
     * A row written before ids existed carries its single key in `dedup_key` and no
     * `reservation_id`. Reading it as one natural key and minting an id is what lets that
     * ledger keep the triage rulings already made in it; the tool rewrites the header row with
     * every write, so the shape converges on the first scan and the fallback never fires twice.
     */
    private fun keysOf(index: Map<String, Int>, row: List<String>): List<String> {
        val cell = row.cell(index, NATURAL_KEYS) ?: return listOfNotNull(row.cell(index, LEGACY_DEDUP_KEY))
        // A key holds `|`, and a confirmation code inside one is stored verbatim and may hold
        // `;` or `:` (DATA-MODEL.md §1), so the list is JSON rather than delimited. A cell
        // somebody has typed into is one key, not a broken list.
        return runCatching { Json.decodeFromString<List<String>>(cell) }
            .getOrElse { listOf(cell) }
            .filter { it.isNotEmpty() }
    }

    private const val LEGACY_DEDUP_KEY = "dedup_key"
}

/**
 * The hand-editable vendor table (DATA-MODEL.md §2 `Providers`). Seeded once at sheet creation
 * and human-owned from then on — normalisation is a suggestion you correct, so the tool reads
 * this tab and never writes it again.
 */
object ProvidersTab {
    const val TITLE = "Providers"

    const val PROVIDER_ID = "provider_id"
    const val DISPLAY_NAME = "display_name"
    const val KIND = "kind"
    const val DOMAINS = "domains"
    const val NOTES = "notes"

    val headers = listOf(PROVIDER_ID, DISPLAY_NAME, KIND, DOMAINS, NOTES)

    val descriptions = listOf(
        "provider_<lower_snake>; appears in Reservations.provider_id",
        "How this vendor is shown",
        ProviderKind.entries.joinToString(" ") { it.wire },
        "Sender domains, ';'-delimited. A subdomain of one listed here matches too, " +
            "so an ESP needs a row only when its domain is not the brand's.",
        "Anything you like",
    )

    fun toRow(p: Provider): List<String> = headers.map { header ->
        when (header) {
            PROVIDER_ID -> p.providerId
            DISPLAY_NAME -> p.displayName
            KIND -> p.kind.wire
            DOMAINS -> p.domains.joinToString(";")
            NOTES -> p.notes
            else -> null
        }.orEmpty()
    }

    fun read(rows: List<List<String>>): List<Provider> {
        if (rows.isEmpty()) return emptyList()
        val index = Header.index(TITLE, rows.first(), listOf(PROVIDER_ID))
        return rows.drop(1).mapNotNull { row ->
            val id = row.cell(index, PROVIDER_ID) ?: return@mapNotNull null
            Provider(
                providerId = id,
                displayName = row.cell(index, DISPLAY_NAME) ?: id.removePrefix(ProviderDirectory.PREFIX),
                kind = row.cell(index, KIND)
                    ?.let { runCatching { ProviderKind.of(it) }.getOrNull() } ?: ProviderKind.OTHER,
                domains = row.cell(index, DOMAINS)?.split(";")?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }.orEmpty(),
                notes = row.cell(index, NOTES),
            )
        }
    }
}

/**
 * Places the airport table cannot hold — stations, hotels, cities, a venue. Hand-written and
 * read-only to the tool, like `Providers`: the 9,000 airports resolved at build time ship as an
 * asset rather than as 9,000 rows nobody would scroll past (tools/places).
 */
object PlacesTab {
    const val TITLE = "Places"

    const val PLACE_ID = "place_id"
    const val NAME = "name"
    const val KIND = "kind"
    const val AIRPORT_CODE = "airport_code"
    const val CITY = "city"
    const val COUNTRY = "country"
    const val LATITUDE = "latitude"
    const val LONGITUDE = "longitude"
    const val TIMEZONE = "timezone"
    const val ALIASES = "aliases"
    const val VERIFIED = "verified"

    val headers = listOf(
        PLACE_ID, NAME, KIND, AIRPORT_CODE, CITY, COUNTRY,
        LATITUDE, LONGITUDE, TIMEZONE, ALIASES, VERIFIED,
    )

    val descriptions = listOf(
        "place_<lower_snake>; appears in Reservations.from_place_id",
        "Display name",
        PlaceKind.entries.joinToString(" ") { it.wire },
        "Airport or station code, where one exists",
        "",
        "ISO 3166-1 alpha-2",
        "Decimal degrees",
        "Decimal degrees",
        "IANA name, e.g. Asia/Tokyo. This is what fills a reservation's zone.",
        "Alternate names that resolve here, ';'-delimited — how a vendor spells the station",
        "TRUE once you have confirmed the row",
    )

    /** Only the zone is date-shaped enough for Sheets to coerce; the codes are not numbers. */
    val plainTextColumns = listOf(AIRPORT_CODE, TIMEZONE)

    fun read(rows: List<List<String>>): List<Place> {
        if (rows.isEmpty()) return emptyList()
        val index = Header.index(TITLE, rows.first(), listOf(PLACE_ID))
        return rows.drop(1).mapNotNull { row ->
            val id = row.cell(index, PLACE_ID) ?: return@mapNotNull null
            Place(
                placeId = id,
                name = row.cell(index, NAME) ?: id.removePrefix(PlaceDirectory.PREFIX),
                kind = row.cell(index, KIND)
                    ?.let { runCatching { PlaceKind.of(it) }.getOrNull() } ?: PlaceKind.OTHER,
                airportCode = row.cell(index, AIRPORT_CODE),
                city = row.cell(index, CITY),
                country = row.cell(index, COUNTRY),
                latitude = row.cell(index, LATITUDE)?.toDoubleOrNull(),
                longitude = row.cell(index, LONGITUDE)?.toDoubleOrNull(),
                timezone = row.cell(index, TIMEZONE),
                aliases = row.cell(index, ALIASES)?.split(";")?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }.orEmpty(),
                verified = bool(row.cell(index, VERIFIED)),
            )
        }
    }
}
