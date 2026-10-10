package extract

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import ledger.BookingStatus
import ledger.ParseConfidence
import ledger.ParsedReservation
import ledger.Precision
import ledger.ReservationType
import ledger.WallTime
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/**
 * Maps Google's Gmail markup vocabulary onto the ledger's own types.
 *
 * A taxi is deliberately `other` rather than `car`: `car` means a rental in the key derivation
 * table, and letting a ride to the airport satisfy `outbound_travel` would be a
 * false positive in exactly the direction the readiness engine must not fail.
 */
object SchemaOrg {

    private val RESERVATION_TYPES = mapOf(
        "FlightReservation" to ReservationType.FLIGHT,
        "LodgingReservation" to ReservationType.LODGING,
        "TrainReservation" to ReservationType.RAIL,
        "BusReservation" to ReservationType.BUS,
        "RentalCarReservation" to ReservationType.CAR,
        "BoatReservation" to ReservationType.FERRY,
        "EventReservation" to ReservationType.EVENT,
        "FoodEstablishmentReservation" to ReservationType.DINING,
        "TaxiReservation" to ReservationType.OTHER,
        "Reservation" to ReservationType.OTHER,
    )

    fun isReservation(node: JsonObject) = typesOf(node).any { it in RESERVATION_TYPES }

    /** Every reservation object anywhere in a JSON-LD document, including `@graph` wrappers. */
    fun reservationsIn(root: JsonElement): List<JsonObject> = buildList {
        fun walk(node: JsonElement) {
            when (node) {
                is JsonObject -> {
                    if (isReservation(node)) add(node)
                    node.values.forEach(::walk)
                }
                is JsonArray -> node.forEach(::walk)
                else -> Unit
            }
        }
        walk(root)
    }

    /** One reservation object yields several results when it carries several legs. */
    fun toReservations(node: JsonObject): List<ParsedReservation> {
        val type = typesOf(node).firstNotNullOfOrNull { RESERVATION_TYPES[it] } ?: return emptyList()
        val legs = node["reservationFor"].asObjects().ifEmpty { listOf(JsonObject(emptyMap())) }
        return legs.map { leg -> toReservation(type, node, leg) }
    }

    private fun toReservation(type: ReservationType, node: JsonObject, leg: JsonObject): ParsedReservation {
        val provider = providerOf(type, node, leg)
        val carrier = carrierCodeOf(type, leg)
        val number = serviceNumberOf(type, leg, carrier)
        // A rental states where the car is collected on the reservation; its leg is the car.
        val from = leg.place(fromKeys(type)) ?: node.place(fromKeys(type)) ?: leg.selfAsPlace(type)
        val to = leg.place(toKeys(type)) ?: node.place(toKeys(type))
        // schema.org hangs times off the leg for a Flight and off the reservation for a stay
        // or a rental, so both nodes are consulted with the same keys.
        val start = leg.time(startKeys(type)) ?: node.time(startKeys(type) + listOf("startDate", "startTime"))
        val end = leg.time(endKeys(type)) ?: node.time(endKeys(type) + listOf("endDate", "endTime"))

        val parsed = ParsedReservation(
            type = type,
            bookingStatus = statusOf(node),
            title = titleOf(type, provider, carrier, number, from, to, leg),
            provider = provider,
            carrierCode = carrier,
            serviceNumber = number,
            confirmation = node.text("reservationNumber"),
            start = start,
            end = end,
            fromName = from?.display,
            toName = to?.display,
            travelers = travelersOf(node),
        )
        return parsed.copy(parseConfidence = confidenceOf(parsed))
    }

    // --- field selection per reservation type -------------------------------------------------

    /** A hotel, venue or restaurant *is* its own place; there is no separate location node. */
    private fun JsonObject.selfAsPlace(type: ReservationType): Place? {
        if (type !in setOf(ReservationType.LODGING, ReservationType.EVENT, ReservationType.DINING)) return null
        val parts = listOfNotNull(text("name"), obj("address")?.text("addressLocality")).distinct()
        return if (parts.isEmpty()) null else Place(parts.joinToString(", "), null)
    }

    private fun fromKeys(type: ReservationType) = when (type) {
        ReservationType.FLIGHT -> listOf("departureAirport")
        ReservationType.RAIL -> listOf("departureStation")
        ReservationType.BUS -> listOf("departureBusStop")
        ReservationType.FERRY -> listOf("departureBoatTerminal")
        ReservationType.CAR -> listOf("pickupLocation")
        else -> listOf("location", "address")
    }

    private fun toKeys(type: ReservationType) = when (type) {
        ReservationType.FLIGHT -> listOf("arrivalAirport")
        ReservationType.RAIL -> listOf("arrivalStation")
        ReservationType.BUS -> listOf("arrivalBusStop")
        ReservationType.FERRY -> listOf("arrivalBoatTerminal")
        ReservationType.CAR -> listOf("dropoffLocation")
        else -> emptyList()
    }

    private fun startKeys(type: ReservationType) = when (type) {
        ReservationType.LODGING -> listOf("checkinTime", "checkinDate")
        ReservationType.CAR -> listOf("pickupTime")
        ReservationType.EVENT, ReservationType.DINING -> listOf("startDate", "startTime")
        else -> listOf("departureTime")
    }

    private fun endKeys(type: ReservationType) = when (type) {
        ReservationType.LODGING -> listOf("checkoutTime", "checkoutDate")
        ReservationType.CAR -> listOf("dropoffTime")
        ReservationType.EVENT, ReservationType.DINING -> listOf("endDate", "endTime")
        else -> listOf("arrivalTime")
    }

    // --- individual fields --------------------------------------------------------------------

    private fun statusOf(node: JsonObject): BookingStatus {
        val raw = node.text("reservationStatus")?.substringAfterLast('/').orEmpty()
        return when {
            raw.endsWith("Cancelled", ignoreCase = true) -> BookingStatus.CANCELLED
            raw.endsWith("Hold", ignoreCase = true) -> BookingStatus.HELD
            raw.endsWith("Pending", ignoreCase = true) -> BookingStatus.HELD
            else -> BookingStatus.CONFIRMED
        }
    }

    private fun providerOf(type: ReservationType, node: JsonObject, leg: JsonObject): String? = when (type) {
        ReservationType.FLIGHT -> leg.obj("airline")?.text("name") ?: leg.obj("airline")?.text("iataCode")
        ReservationType.RAIL, ReservationType.BUS, ReservationType.FERRY ->
            leg.obj("provider")?.text("name") ?: leg.text("trainName") ?: leg.text("busName")
        // The leg's own name is the car class ("Compact SUV"), which is nobody you rent from.
        ReservationType.CAR -> leg.obj("rentalCompany")?.text("name") ?: node.obj("provider")?.text("name")
            ?: leg.text("name")
        else -> leg.text("name") ?: leg.obj("provider")?.text("name")
    } ?: node.obj("provider")?.text("name") ?: node.obj("broker")?.text("name")

    private fun carrierCodeOf(type: ReservationType, leg: JsonObject): String? = when (type) {
        ReservationType.FLIGHT -> leg.obj("airline")?.text("iataCode")
        else -> null
    }

    /**
     * Emitters disagree on whether `flightNumber` carries the carrier prefix, so a leading
     * carrier code is stripped: without it "LX110" and "110" key as two different flights.
     */
    private fun serviceNumberOf(type: ReservationType, leg: JsonObject, carrier: String?): String? {
        val raw = when (type) {
            ReservationType.FLIGHT -> leg.text("flightNumber")
            ReservationType.RAIL -> leg.text("trainNumber")
            ReservationType.BUS -> leg.text("busNumber")
            else -> null
        } ?: return null
        val trimmed = raw.trim().replace(" ", "")
        return if (carrier != null && trimmed.startsWith(carrier, ignoreCase = true))
            trimmed.removeRange(0, carrier.length).ifEmpty { trimmed }
        else trimmed
    }

    private fun travelersOf(node: JsonObject): List<String> =
        node["underName"].asObjects().mapNotNull { it.text("name") }

    private fun titleOf(
        type: ReservationType,
        provider: String?,
        carrier: String?,
        number: String?,
        from: Place?,
        to: Place?,
        leg: JsonObject,
    ): String {
        val serviceName = carrier ?: leg.text("trainName") ?: leg.text("busName")
        val service = listOfNotNull(serviceName, number).joinToString(" ").ifEmpty { null }
        val route = listOfNotNull(from?.code ?: from?.display, to?.code ?: to?.display)
            .takeIf { it.size == 2 && it[0] != it[1] }?.joinToString("→")
        return listOfNotNull(service ?: provider, route).joinToString(" ")
            .ifEmpty { leg.text("name") ?: provider ?: type.wire }
    }

    /**
     * A complete parse reads `confirmed`; anything partial reads `review` so it lands in triage.
     * "Complete" is per type because the types carry different required fields.
     */
    private fun confidenceOf(r: ParsedReservation): ParseConfidence {
        val complete = when (r.type) {
            ReservationType.FLIGHT, ReservationType.RAIL, ReservationType.BUS ->
                r.carrierCode != null || r.serviceNumber != null
            ReservationType.LODGING -> r.start != null && r.end != null
            else -> true
        } && r.start != null && r.confirmation != null
        return if (complete) ParseConfidence.CONFIRMED else ParseConfidence.REVIEW
    }

    // --- JSON access --------------------------------------------------------------------------

    private data class Place(val display: String, val code: String?)

    private fun JsonObject.place(keys: List<String>): Place? {
        val node = keys.firstNotNullOfOrNull { obj(it) }
            ?: keys.firstNotNullOfOrNull { text(it) }?.let { return Place(it, null) }
            ?: return null
        val code = node.text("iataCode") ?: node.text("identifier")
        val name = node.text("name") ?: node.obj("address")?.text("addressLocality")
        val display = when {
            name != null && code != null -> "$name ($code)"
            else -> name ?: code ?: return null
        }
        return Place(display, code)
    }

    private fun JsonObject.time(keys: List<String>): WallTime? =
        keys.firstNotNullOfOrNull { text(it) }?.let(::parseTime)

    /**
     * A zone-bearing `Z` timestamp keeps `UTC` as its zone; a numeric offset keeps none, because
     * an offset cannot be turned back into an IANA zone.
     */
    fun parseTime(raw: String): WallTime? {
        val text = raw.trim()
        runCatching {
            val offset = OffsetDateTime.parse(text)
            val zone = if (offset.offset.totalSeconds == 0 && text.endsWith("Z", ignoreCase = true)) "UTC" else null
            return WallTime(offset.toLocalDateTime(), Precision.DATETIME, zone)
        }
        runCatching { return WallTime.dateTime(LocalDateTime.parse(text)) }
        runCatching { return WallTime.date(LocalDate.parse(text)) }
        return runCatching { WallTime.dateTime(LocalDateTime.parse(text.substringBefore('+').substringBefore('Z'))) }
            .getOrElse { if (it is DateTimeParseException) null else throw it }
    }

    private fun typesOf(node: JsonObject): List<String> =
        node["@type"].asStrings().map { it.substringAfterLast('/') }

    private fun JsonObject.obj(key: String) = this[key] as? JsonObject

    /**
     * A property repeated inside one scope becomes an array — emitters routinely state
     * `reservationNumber` twice, once as a `meta` and once visibly. Reading only a scalar
     * dropped the value entirely, which cost every such reservation its confirmation and with
     * it the dedup key that distinguishes two travellers on separate bookings.
     */
    private fun JsonObject.text(key: String): String? {
        val candidates = when (val node = this[key]) {
            is JsonPrimitive -> listOf(node)
            is JsonArray -> node.filterIsInstance<JsonPrimitive>()
            else -> emptyList()
        }
        return candidates.firstNotNullOfOrNull { primitive ->
            primitive.takeIf { it.isString || it.content.toDoubleOrNull() != null }
                ?.content?.trim()
                ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        }
    }

    private fun JsonElement?.asObjects(): List<JsonObject> = when (this) {
        is JsonObject -> listOf(this)
        is JsonArray -> filterIsInstance<JsonObject>()
        else -> emptyList()
    }

    private fun JsonElement?.asStrings(): List<String> = when (this) {
        is JsonPrimitive -> listOf(content)
        is JsonArray -> mapNotNull { (it as? JsonPrimitive)?.content }
        else -> emptyList()
    }
}
