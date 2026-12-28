package extract

import extract.rules.VendorRules
import ledger.BookingStatus
import ledger.Cities
import ledger.ParseConfidence
import ledger.ParsedReservation
import ledger.PlaceDirectory
import ledger.ProviderDirectory
import ledger.ReservationType
import ledger.WallTime
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** A booking read from pasted text, and the exact words it was read from. */
data class PastedBooking(val parsed: ParsedReservation, val quotes: List<String> = emptyList())

/**
 * Reads the text of a confirmation somebody copied. The chain goes first, as for mail. What it cannot
 * read is then read by labels and shapes, a guess no scan is allowed: here a person sees every field
 * before it is kept. A field nothing states is left out, never filled in.
 */
class PastedText(private val today: LocalDate, private val cities: Cities) {

    fun read(text: String, html: String? = null): List<PastedBooking> {
        if (text.isBlank()) return emptyList()
        val byChain = chain(text, html)
        if (byChain.isNotEmpty()) return byChain.map { PastedBooking(it.named()) }
        return segments(text).mapNotNull(::readOne)
    }

    /** A ride is kept under its number, which a rule may have put beside a longer title of its own. */
    private fun ParsedReservation.named(): ParsedReservation {
        val service = listOfNotNull(carrierCode ?: provider, serviceNumber).joinToString(" ")
        val ridden = type.isLeg || type == ReservationType.CAR
        return copy(title = if (ridden && service.isNotEmpty()) service else title, parseConfidence = ParseConfidence.REVIEW)
    }

    private fun chain(text: String, html: String?): List<ParsedReservation> {
        val lines = text.lines().map(String::trim).filter(String::isNotEmpty)
        val subject = lines.firstOrNull { it.startsWith("Subject:", ignoreCase = true) }?.substringAfter(':')?.trim() ?: lines.first()
        val document = MimeDocument(
            subject = subject, from = null, sentAt = null,
            htmlParts = listOfNotNull(html?.takeIf(String::isNotBlank)), textParts = listOf(text),
            calendarParts = if ("BEGIN:VCALENDAR" in text) listOf(text) else emptyList(),
            attachmentTypes = emptyList(),
        )
        val unsigned = ExtractorChain(listOf(StructuredMarkup, CalendarInvites)).run(document).reservations.dated()
        if (unsigned.isNotEmpty()) return unsigned
        // Pasted text has lost its sender, which is what a vendor rule goes by, so the brand it names stands in.
        return VENDORS.asSequence()
            .filter { (brand, _) -> Regex("""\b${Regex.escape(brand)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) }
            .map { (_, domain) -> ExtractorChain(listOf(VendorRules)).run(document.copy(from = "booking@$domain")).reservations.dated() }
            .firstOrNull { it.isNotEmpty() }.orEmpty()
    }

    private fun List<ParsedReservation>.dated() = if (any { it.start != null }) this else emptyList()

    /** One stretch of text to a flight, cut at the line that names each new flight number. */
    private fun segments(text: String): List<String> {
        if (typeOf(text) != ReservationType.FLIGHT) return listOf(text)
        val starts = FLIGHT_NUMBER.findAll(text).filter { it.isFlight(text) }.distinctBy { it.value.filterNot(Char::isWhitespace) }
            .map { text.lastIndexOf('\n', it.range.first) + 1 }.distinct().toList()
        if (starts.size < 2) return listOf(text)
        val shared = text.substring(0, starts.first())
        return starts.mapIndexed { index, at ->
            val end = starts.getOrNull(index + 1) ?: text.length
            text.substring(at, end) + "\n" + if (index == 0) shared else shared.lines().filter { CONFIRMATION.containsMatchIn(it) }.joinToString("\n")
        }
    }

    private fun readOne(text: String): PastedBooking? {
        val type = typeOf(text) ?: return null
        val quotes = mutableListOf<String>()
        val confirmation = CONFIRMATION.findAll(text).map { it.groupValues[1] }
            .firstOrNull { code -> code.any(Char::isDigit) || code.length == PNR && code.all(Char::isUpperCase) }?.also { quotes += it }
        val dates = datesIn(text)
        val (start, end) = span(text, dates, type, quotes)
        val parsed = ParsedReservation(
            type = type, bookingStatus = if (CANCELLED.containsMatchIn(text)) BookingStatus.CANCELLED else BookingStatus.CONFIRMED,
            title = "", confirmation = confirmation, start = start, end = end, parseConfidence = ParseConfidence.REVIEW,
        )
        val read = when {
            type.isLeg -> leg(parsed, text, quotes)
            type == ReservationType.CAR -> car(parsed, text, quotes)
            else -> place(parsed, text, quotes)
        }
        val said = listOf(read.start, read.confirmation, read.fromName, read.title.ifEmpty { null })
        return if (said.count { it != null } < 2) null else PastedBooking(read, quotes.distinct())
    }

    private fun typeOf(text: String): ReservationType? {
        val words = ONLINE_CHECK_IN.replace(text, "")
        return SIGNS.map { (type, signs) -> type to signs.count { it.containsMatchIn(words) } }
            .filter { it.second > 0 }.maxByOrNull { it.second }?.first
    }

    // Dates and times

    private data class Dated(val at: IntRange, val date: LocalDate, val quote: String)

    private fun datesIn(text: String): List<Dated> {
        val found = mutableListOf<Dated>()
        fun add(match: MatchResult, date: LocalDate?) {
            if (date != null && found.none { it.at.first <= match.range.last && match.range.first <= it.at.last }) {
                found += Dated(match.range, date, match.value.trim())
            }
        }
        fun day(year: Int, month: Int?, day: Int) = month?.let { runCatching { LocalDate.of(year, it, day) }.getOrNull() }
        ISO.findAll(text).forEach { m -> add(m, runCatching { LocalDate.parse(m.value) }.getOrNull()) }
        MONTH_FIRST.findAll(text).forEach { m ->
            val (weekday, month, day, year) = m.destructured
            add(m, if (year.isEmpty()) nearest(weekday, TextDates.monthNumber(month), day.toInt()) else day(year.toInt(), TextDates.monthNumber(month), day.toInt()))
        }
        DAY_FIRST.findAll(text).forEach { m ->
            val (weekday, day, month, year) = m.destructured
            add(m, if (year.isEmpty()) nearest(weekday, TextDates.monthNumber(month), day.toInt()) else day(year.toInt(), TextDates.monthNumber(month), day.toInt()))
        }
        SLASHED.findAll(text).forEach { m ->
            val (first, second, year) = m.destructured
            // US order, as everywhere else in the app, unless only the other order is a date.
            add(m, day(year.toInt(), first.toInt(), second.toInt()) ?: day(year.toInt(), second.toInt(), first.toInt()))
        }
        return found.sortedBy { it.at.first }
    }

    /** A date with no year is the next one to come, on the weekday it was given when it was given one. */
    private fun nearest(weekday: String, month: Int?, day: Int): LocalDate? {
        val named = DayOfWeek.entries.firstOrNull { weekday.length >= 3 && it.name.startsWith(weekday.take(3).uppercase()) }
        return (0..1).mapNotNull { ahead -> month?.let { runCatching { LocalDate.of(today.year + ahead, it, day) }.getOrNull() } }
            .firstOrNull { it >= today.minusDays(RECENT) && (named == null || it.dayOfWeek == named) }
    }

    private fun span(text: String, dates: List<Dated>, type: ReservationType, quotes: MutableList<String>): Pair<WallTime?, WallTime?> {
        val (startLabel, endLabel) = when {
            type.isLeg -> DEPARTS to ARRIVES
            type == ReservationType.CAR -> PICK_UP to DROP_OFF
            type == ReservationType.LODGING -> CHECK_IN to CHECK_OUT
            else -> null to null
        }
        val opens = startLabel?.let { labelled(text, dates, it, endLabel!!) } ?: dates.firstOrNull()
        val closes = endLabel?.let { labelled(text, dates, it, startLabel!!) }?.takeIf { it != opens }
            ?: dates.firstOrNull { opens != null && it.at.first > opens.at.first && it.date > opens.date && !type.isLeg }
        quotes += listOfNotNull(opens?.quote, closes?.quote)
        val nights = NIGHTS.find(text)?.takeIf { type == ReservationType.LODGING }
        val lastDay = closes?.date ?: nights?.let { opens?.date?.plusDays(it.groupValues[1].toLong()) }?.also { quotes += nights.value }
        if (type.isLeg) return legTimes(text, opens, closes, quotes)
        fun at(date: LocalDate?, dated: Dated?, label: Regex?) = date?.let { day ->
            val clock = dated?.let { clockBeside(text, it, dates) } ?: label?.let { clockAfter(text, it) }
            if (clock == null) WallTime.date(day) else WallTime.dateTime(day.atTime(clock.first)).also { quotes += clock.second }
        }
        return at(opens?.date, opens, startLabel) to at(lastDay, closes, endLabel)
    }

    private fun legTimes(text: String, opens: Dated?, closes: Dated?, quotes: MutableList<String>): Pair<WallTime?, WallTime?> {
        if (opens == null) return null to null
        val clocks = CLOCK.findAll(text).mapNotNull { m -> clock(m)?.let { m.value.trim() to it } }.distinct().toList()
        val leaves = clockAfter(text, DEPARTS) ?: clocks.firstOrNull()?.let { it.second to it.first }
        val lands = clockAfter(text, ARRIVES) ?: clocks.firstOrNull { it.second != leaves?.first }?.let { it.second to it.first }
        quotes += listOfNotNull(leaves?.second, lands?.second)
        val start = leaves?.let { WallTime.dateTime(opens.date.atTime(it.first)) } ?: WallTime.date(opens.date)
        val end = when {
            lands == null || leaves == null -> closes?.let { WallTime.date(it.date) }
            closes != null -> WallTime.dateTime(closes.date.atTime(lands.first))
            else -> {
                val codes = route(text)
                WallTime.dateTime(TextDates.arrival(opens.date.atTime(leaves.first), lands.first, codes?.first, codes?.second))
            }
        }
        return start to end
    }

    /** The first date after [label], unless [other] comes between them. */
    private fun labelled(text: String, dates: List<Dated>, label: Regex, other: Regex): Dated? = label.findAll(text).firstNotNullOfOrNull { found ->
        dates.firstOrNull { it.at.first > found.range.last && it.at.first - found.range.last < REACH }
            ?.takeIf { date -> !other.containsMatchIn(text.substring(found.range.last + 1, date.at.first)) }
    }

    private fun clockBeside(text: String, date: Dated, dates: List<Dated>): Pair<LocalTime, String>? {
        val until = dates.firstOrNull { it.at.first > date.at.first }?.at?.first ?: text.length
        val after = text.substring(date.at.last + 1, minOf(until, date.at.last + 1 + BESIDE).coerceAtLeast(date.at.last + 1))
        val sameLabel = LABELS.find(after)?.let { after.substring(0, it.range.first) } ?: after
        return CLOCK.findAll(sameLabel).firstNotNullOfOrNull { m -> clock(m)?.let { it to m.value.trim() } }
    }

    private fun clockAfter(text: String, label: Regex): Pair<LocalTime, String>? = label.findAll(text).firstNotNullOfOrNull { found ->
        val rest = text.substring(found.range.last + 1).take(REACH)
        val own = LABELS.find(rest)?.let { rest.substring(0, it.range.first) } ?: rest
        CLOCK.findAll(own).firstNotNullOfOrNull { m -> clock(m)?.let { it to m.value.trim() } }
    }

    private fun clock(match: MatchResult): LocalTime? {
        val (hours, minutes, half) = match.destructured
        if (minutes.isEmpty() && half.isEmpty()) return null
        val hour = hours.toInt()
        val at = when (half.firstOrNull()?.lowercaseChar()) {
            'p' -> if (hour < 12) hour + 12 else hour
            'a' -> if (hour == 12) 0 else hour
            else -> hour
        }
        return runCatching { LocalTime.of(at, minutes.ifEmpty { "0" }.toInt()) }.getOrNull()
    }

    // What it is and where

    private fun leg(parsed: ParsedReservation, text: String, quotes: MutableList<String>): ParsedReservation {
        val number = FLIGHT_NUMBER.findAll(text).firstOrNull { parsed.type == ReservationType.FLIGHT && it.isFlight(text) }
        val ridden = SERVICE_NUMBER.find(text)?.takeIf { parsed.type != ReservationType.FLIGHT }
        val vendor = vendorIn(text)
        val route = route(text)
        quotes += listOfNotNull(number?.value, ridden?.value, route?.first, route?.second)
        val carrier = number?.groupValues?.get(1)
        val service = number?.groupValues?.get(2) ?: ridden?.groupValues?.get(1)
        return parsed.copy(
            title = listOfNotNull(carrier ?: vendor, service).joinToString(" "),
            provider = vendor, carrierCode = carrier, serviceNumber = service, fromName = route?.first, toName = route?.second,
        )
    }

    private fun route(text: String): Pair<String, String>? {
        val codes = CODE.findAll(text).map { it.value }.filter { it !in NOT_AIRPORTS && PlaceDirectory.airports.resolve(it) != null }.distinct().take(2).toList()
        if (codes.size == 2) return codes[0] to codes[1]
        val named = ROUTE.findAll(text).firstOrNull { cities.exactCity(it.groupValues[1].substringBefore(',').trim()) != null || cities.knownCity(it.groupValues[2]) != null }
        return named?.let { it.groupValues[1].trim() to it.groupValues[2].trim() }
    }

    private fun car(parsed: ParsedReservation, text: String, quotes: MutableList<String>): ParsedReservation {
        val vendor = vendorIn(text)
        fun at(label: Regex) = label.findAll(text).firstNotNullOfOrNull { found ->
            val rest = text.substring(found.range.last + 1).take(REACH).let { near -> LABELS.find(near)?.let { near.substring(0, it.range.first) } ?: near }
            CODE.findAll(rest).map { it.value }.firstOrNull { it !in NOT_AIRPORTS && PlaceDirectory.airports.resolve(it) != null }
                ?: rest.lines().flatMap { it.split(',') }.map { it.trim(' ', ':', '.') }.firstOrNull { cities.exactCity(it) != null }
        }
        val out = at(PICK_UP)
        val back = at(DROP_OFF) ?: out.takeIf { SAME_PLACE.containsMatchIn(text) }
        quotes += listOfNotNull(vendor, out, back)
        return parsed.copy(title = vendor.orEmpty(), provider = vendor, fromName = out, toName = back)
    }

    private fun place(parsed: ParsedReservation, text: String, quotes: MutableList<String>): ParsedReservation {
        val name = nameIn(text)
        val city = text.lineSequence().filter { line -> name == null || line.trim() != name }
            .flatMap { it.split(',') }.map { it.trim(' ', '.', ':', '(', ')') }
            .filter { part -> cities.exactCity(part) != null }.toList()
            .let { found -> found.firstOrNull { !cities.isHome(it) } ?: found.firstOrNull() }
            ?: IN_CITY.findAll(text).map { it.groupValues[1] }.firstOrNull { cities.exactCity(it) != null }
        quotes += listOfNotNull(name, city)
        return parsed.copy(
            title = name.orEmpty(), provider = vendorIn(text)?.takeIf { it != name },
            fromName = listOfNotNull(name, city).joinToString(", ").ifEmpty { null },
        )
    }

    private fun nameIn(text: String): String? {
        val introduced = NAME_AFTER.asSequence().mapNotNull { it.find(text)?.groupValues?.get(1) }
        val alone = text.lineSequence().map(String::trim).filter { line ->
            ':' !in line && line.isTitle() && NAME_KIND.containsMatchIn(line) && !ABOUT_A_BOOKING.containsMatchIn(line)
        }
        return (introduced + alone).map { it.trim(' ', '.', ',', '!') }.firstOrNull { it.length > 2 && cities.exactCity(it) == null }
    }

    private fun String.isTitle(): Boolean = split(' ').let { words ->
        words.size <= NAME_WORDS && firstOrNull()?.isUpperCase() == true && words.none { it.length > SMALL_WORD && it.first().isLowerCase() }
    }

    private fun vendorIn(text: String): String? = ProviderDirectory.builtIn.providers.map { it.displayName }
        .filter { it.length > 2 }.sortedByDescending { it.length }
        .firstOrNull { Regex("""(?<![\w])${Regex.escape(it)}(?![\w])""").containsMatchIn(text) }

    /** `AC 14` is a flight beside the word, and could be anything without it. */
    private fun MatchResult.isFlight(text: String): Boolean {
        val before = text.substring(maxOf(0, range.first - NEAR), range.first)
        return FLIGHT_WORD.containsMatchIn(before) || groupValues[2].length >= 2 && FLIGHT_WORD.containsMatchIn(text)
    }

    private companion object {
        val VENDORS = listOf(
            "Booking.com" to "booking.com", "Airbnb" to "airbnb.com", "Vrbo" to "vrbo.com", "IHG" to "ihg.com",
            "Expedia" to "expedia.com", "Capital One" to "capitalonetravel.com", "Avis" to "avis.com", "Amtrak" to "amtrak.com",
            "Southwest" to "southwest.com", "United" to "united.com", "Delta" to "delta.com",
        )

        private fun sign(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)

        /** Earlier types win a tie: a rental agreement mentions flights, and a flight mentions hotels. */
        val SIGNS = listOf(
            ReservationType.CAR to listOf(sign("""\bpick-?\s?up\b"""), sign("""\b(drop-?\s?off|return)\b"""), sign("""\b(car|vehicle|rental)\b""")),
            ReservationType.FLIGHT to listOf(
                sign("""\bflight\b"""), sign("""\b(airlines?|airways|boarding pass|seat)\b"""), sign("""\b(terminal|gate|nonstop|layover)\b"""),
            ),
            ReservationType.RAIL to listOf(sign("""\btrains?\b"""), sign("""\b(rail|railway|coach class|platform|station)\b"""), sign("""\bamtrak\b""")),
            ReservationType.BUS to listOf(sign("""\bbus\b"""), sign("""\b(flixbus|greyhound|megabus|bus stop)\b""")),
            ReservationType.FERRY to listOf(sign("""\bferry\b"""), sign("""\b(sailing|port|vessel)\b""")),
            ReservationType.LODGING to listOf(
                sign("""\bcheck-?\s?out\b"""), sign("""\bcheck-?\s?in\b"""), sign("""\bnights?\b"""), sign("""\b(room|guests?|hotel|inn|hostel|apartment|suites?)\b"""),
            ),
            ReservationType.DINING to listOf(sign("""\btable for\b"""), sign("""\b(restaurant|party of|diners?)\b""")),
        )
        val ONLINE_CHECK_IN = sign("""\b(online|mobile|web) check-?\s?in\b|\bcheck-?\s?in (online|opens|is open|for your flight)\b""")
        val CANCELLED = sign("""\b(has been|is|was) cancell?ed\b""")

        private const val MONTH = """(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|June?|July?|Aug(?:ust)?|Sept?(?:ember)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\.?"""
        private const val WEEKDAY = """(?:(Mon|Tue|Tues|Wed|Thu|Thur|Thurs|Fri|Sat|Sun)[a-z]*\.?,?\s+)?"""
        private const val YEAR = """(?:,?\s+(20\d\d))?\b"""
        val ISO = Regex("""\b20\d\d-\d\d-\d\d\b""")
        val MONTH_FIRST = sign("""$WEEKDAY\b$MONTH\s+(\d{1,2})(?:st|nd|rd|th)?$YEAR(?!:)""")
        val DAY_FIRST = sign("""$WEEKDAY\b(\d{1,2})(?:st|nd|rd|th)?\s+(?:of\s+)?$MONTH$YEAR(?!:)""")
        val SLASHED = Regex("""\b(\d{1,2})/(\d{1,2})/(20\d\d)\b""")
        val CLOCK = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*([AaPp]\.?[Mm]\b\.?)?""")

        val CHECK_IN = sign("""\b(check-?\s?in|arrival|arriving|arrive)\b""")
        val CHECK_OUT = sign("""\b(check-?\s?out|departure|departing|depart)\b""")
        val PICK_UP = sign("""\bpick-?\s?up\b""")
        val DROP_OFF = sign("""\b(drop-?\s?off|return)\b""")
        val DEPARTS = sign("""\b(departs?|departure|departing|leaves?|leaving)\b""")
        val ARRIVES = sign("""\b(arrives?|arrival|arriving|lands)\b""")
        val LABELS = sign("""\b(check-?\s?(in|out)|arriv(al|es?|ing)|depart(s|ure|ing)?|pick-?\s?up|drop-?\s?off|return|lands|leaves)\b""")
        val SAME_PLACE = sign("""\b(same location|return to same)\b""")
        val NIGHTS = sign("""\b(\d{1,2})[ -]nights?\b""")

        val CONFIRMATION = Regex(
            """(?i:\b(?:confirmation|reservation|booking|record locator|locator|reference|itinerary|pnr)\b(?:\s*(?:number|code|no\.?|reference|ref\.?|id|locator|#))*)\s*(?:is\s+)?[:#]?\s*([A-Z0-9](?:[A-Z0-9-]{3,14})[A-Z0-9])\b""",
        )
        val FLIGHT_NUMBER = Regex("""\b([A-Z]{2}|[A-Z]\d|\d[A-Z])\s?#?(\d{1,4})\b""")
        val FLIGHT_WORD = sign("""\b(flight|flights|airlines?|airways)\b""")
        val SERVICE_NUMBER = sign("""\b(?:train|bus|coach|sailing|ferry)\s*(?:number|no\.?|#)?\s*:?\s*([A-Z]{0,3}\s?\d{1,5})\b""")
        val CODE = Regex("""\b[A-Z]{3}\b""")
        val NOT_AIRPORTS = setOf("AND", "THE", "FOR", "YOU", "USD", "EUR", "GBP", "CAD", "PDF", "VAT", "TAX", "FAQ", "NOT", "ALL", "PER", "SAT", "SUN", "MON", "JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC", "TUE", "WED", "THU", "FRI")
        private const val PLACE_NAME = """[\p{Lu}][\p{L}.'-]+(?: [\p{Lu}][\p{L}.'-]+){0,3}"""
        val ROUTE = Regex("""\b(?:[Ff]rom:? )?($PLACE_NAME(?:, [A-Z]{2})?)\s*(?:→|->|–|—| - | to )\s*($PLACE_NAME(?:, [A-Z]{2})?)""")
        val IN_CITY = Regex("""\bin ($PLACE_NAME)""")

        private const val NAME = """([\p{Lu}\d][\p{L}\d&'’.-]*(?: (?:(?:of|the|at|and|de|do|da|du|la|le|del|by|on|&) )*[\p{Lu}\d&][\p{L}\d&'’-]*){0,7})"""
        val NAME_AFTER = listOf(
            Regex("""(?i:\b(?:hotel|property|accommodation)(?: name)?\s*:\s*)$NAME"""),
            Regex("""(?i:\b(?:choosing|booking at|reservation at|stay at|staying at|stay with|table at|welcome to|booking with|reservation with)\s+)(?:the )?$NAME"""),
            Regex("""(?m)^$NAME (?:is expecting you|looks forward)"""),
            Regex("""(?i:\bconfirmed\s*:\s*)$NAME"""),
        )
        val NAME_KIND = sign("""\b(hotel|inn|suites?|resort|hostel|lodge|motel|b&b|guesthouse|apartments?|house|villa|rooms)\b""")
        val ABOUT_A_BOOKING = sign("""\b(your|reservation|booking|confirmation|confirmed|details|summary|policy)\b""")

        const val PNR = 6
        const val REACH = 120
        const val BESIDE = 40
        const val NEAR = 24
        const val NAME_WORDS = 7
        const val SMALL_WORD = 3
        const val RECENT = 30L
    }
}
