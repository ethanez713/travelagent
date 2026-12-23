package extract

import ledger.PlaceDirectory
import ledger.Precision
import ledger.WallTime
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Date and time shapes that appear in vendor prose. Every vendor rule needs these and none of
 * them should own a month table.
 */
object TextDates {

    private val MONTHS = listOf(
        "january", "february", "march", "april", "may", "june",
        "july", "august", "september", "october", "november", "december",
    )

    /** `August 9, 2026` · `Aug 9, 2026` · `AUGUST 9, 2026` */
    val MONTH_DAY_YEAR = Regex("""\b([A-Za-z]{3,9})\s+(\d{1,2}),?\s+(\d{4})\b""")

    /** `8:30 PM` · `08:30 pm` · `20:30` */
    val CLOCK = Regex("""\b(\d{1,2}):(\d{2})\s*([AaPp][Mm])?""")

    fun monthNumber(name: String): Int? {
        val lower = name.lowercase().trimEnd('.')
        return MONTHS.indexOfFirst { it == lower || (lower.length >= 3 && it.startsWith(lower)) }
            .takeIf { it >= 0 }?.plus(1)
    }

    fun date(text: String): LocalDate? {
        val match = MONTH_DAY_YEAR.find(text) ?: return null
        val month = monthNumber(match.groupValues[1]) ?: return null
        return runCatching {
            LocalDate.of(match.groupValues[3].toInt(), month, match.groupValues[2].toInt())
        }.getOrNull()
    }

    /** `5:40 p.m.` and `5:40 PM` are the same time; only the punctuation differs by vendor. */
    private val DOTTED_MERIDIEM = Regex("""(?i)\b([ap])\.\s*m\.""")

    fun time(text: String): LocalTime? {
        val match = CLOCK.find(DOTTED_MERIDIEM.replace(text) { "${it.groupValues[1]}m" }) ?: return null
        var hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        val meridiem = match.groupValues[3].lowercase()
        if (meridiem.startsWith("p") && hour < 12) hour += 12
        if (meridiem.startsWith("a") && hour == 12) hour = 0
        return runCatching { LocalTime.of(hour, minute) }.getOrNull()
    }

    /**
     * A date and, if the same text states one, a time. No zone is claimed: a vendor's prose
     * gives a wall clock and nothing that identifies the zone it belongs to.
     */
    fun wallTime(text: String): WallTime? {
        val date = date(text) ?: return null
        val time = time(text) ?: return WallTime.date(date)
        return WallTime(LocalDateTime.of(date, time), Precision.DATETIME, timezone = null)
    }

    /** `14 Apr 2026` — day first, as European-facing hotel mail states it. */
    val DAY_MONTH_YEAR = Regex("""\b(\d{1,2})\s+([A-Za-z]{3,9})\.?\s+(\d{4})\b""")

    fun dayFirstDate(text: String): LocalDate? {
        val match = DAY_MONTH_YEAR.find(text) ?: return null
        val month = monthNumber(match.groupValues[2]) ?: return null
        return runCatching {
            LocalDate.of(match.groupValues[3].toInt(), month, match.groupValues[1].toInt())
        }.getOrNull()
    }

    /** `09/14/2026`, read US-first because every vendor rule using it is a US carrier. */
    fun slashDate(text: String): LocalDate? {
        val match = Regex("""\b(\d{1,2})/(\d{1,2})/(\d{4})\b""").find(text) ?: return null
        return runCatching {
            LocalDate.of(match.groupValues[3].toInt(), match.groupValues[1].toInt(), match.groupValues[2].toInt())
        }.getOrNull()
    }

    /**
     * When a leg that states only an arrival clock lands: the first day that puts the clock
     * after the departure, each read in its own place's zone. Without both zones, a clock
     * earlier than the departure's is taken for the next day.
     */
    fun arrival(departs: LocalDateTime, clock: LocalTime, from: String?, to: String?): LocalDateTime {
        fun onDay(days: Long) = departs.toLocalDate().plusDays(days).atTime(clock)
        val leavesIn = zoneOf(from)
        val landsIn = zoneOf(to)
        if (leavesIn == null || landsIn == null) return onDay(if (clock < departs.toLocalTime()) 1 else 0)
        val departure = departs.atZone(leavesIn).toInstant()
        return (0L..2L).map(::onDay).first { it.atZone(landsIn).toInstant() > departure }
    }

    private fun zoneOf(place: String?): ZoneId? =
        PlaceDirectory.airports.resolve(place)?.timezone?.let(ZoneId::of)
}
