package ledger

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed interface HolidayDate {
    @Serializable
    @SerialName("fixed")
    data class Fixed(val month: Int, val day: Int) : HolidayDate

    /**
     * The nth ISO weekday of a Gregorian month. [weekday] is 1 = Monday … 7 = Sunday.
     * [nth] is 1..4, or -1 for the last.
     */
    @Serializable
    @SerialName("weekday")
    data class NthWeekday(val month: Int, val weekday: Int, val nth: Int) : HolidayDate

    /** A day of a regular lunar month. A leap month is never this one. */
    @Serializable
    @SerialName("lunar")
    data class Lunar(val month: Int, val day: Int) : HolidayDate
}

fun HolidayDate.describe(): String = when (this) {
    is HolidayDate.Fixed -> "${monthName(month)} $day"
    is HolidayDate.NthWeekday -> {
        val which = if (nth == -1) "Last" else ordinal(nth)
        "$which ${weekdayName(weekday)} of ${monthName(month)}"
    }
    is HolidayDate.Lunar -> "Lunar $month/$day"
}

@Serializable
enum class WeekendSide { BEFORE, AFTER }

@Serializable
data class Holiday(
    val id: String,
    val name: String,
    val date: HolidayDate,
    val on: Boolean = true,
    val destination: String? = null,
    val weekendSide: WeekendSide = WeekendSide.BEFORE,
) {
    /**
     * Where this holiday falls in [year]. For a lunar date, [year] is the lunar year, so the
     * Gregorian day can land in the following calendar year.
     */
    fun occurrence(year: Int): LocalDate? = when (date) {
        is HolidayDate.Fixed -> gregorian(year, date.month, date.day)
        is HolidayDate.NthWeekday -> nthWeekday(year, date.month, date.weekday, date.nth)
        is HolidayDate.Lunar -> ChineseCalendar.toGregorian(year, date.month, date.day)
    }

    fun key(year: Int) = "$id:$year"

    val canFallOnWeekend: Boolean
        get() = when (val rule = date) {
            is HolidayDate.NthWeekday -> rule.weekday !in DayOfWeek.MONDAY.value..DayOfWeek.FRIDAY.value
            else -> true
        }

    companion object {
        val builtIns: List<Holiday> = listOf(
            Holiday("thanksgiving", "Thanksgiving", HolidayDate.NthWeekday(11, DayOfWeek.THURSDAY.value, 4)),
            Holiday("christmas", "Christmas", HolidayDate.Fixed(12, 25)),
            Holiday("lunar-new-year", "Lunar New Year", HolidayDate.Lunar(1, 1)),
            Holiday("mid-autumn", "Mid-Autumn Festival", HolidayDate.Lunar(8, 15)),
        )

        fun newId() = "holiday_" + Ulid.next()
    }
}

/**
 * Nine days, Saturday through the Sunday eight days later. A weekday sits in one such span;
 * a Saturday or Sunday sits in two, and [side] picks the one that puts the extra weekend
 * before or after the holiday.
 */
fun holidayBlock(date: LocalDate, side: WeekendSide): ClosedRange<LocalDate> {
    val daysBack = when (date.dayOfWeek) {
        DayOfWeek.SATURDAY -> if (side == WeekendSide.BEFORE) 7L else 0L
        DayOfWeek.SUNDAY -> if (side == WeekendSide.BEFORE) 8L else 1L
        else -> date.dayOfWeek.value + 1L
    }
    val start = date.minusDays(daysBack)
    return start..start.plusDays(8)
}

object HolidayDrafts {
    data class Occurrence(val key: String, val date: LocalDate, val block: ClosedRange<LocalDate>)

    /** The earliest block still open whose date is within a year. */
    fun next(holiday: Holiday, today: LocalDate): Occurrence? =
        occurrences(holiday, today, 1).firstOrNull { it.date <= today.plusYears(1) }

    /**
     * [count] occurrences whose block ends on or after [from], earliest first, with no horizon.
     * The year before [from] is searched too: a lunar year's late days land in the next Gregorian year.
     */
    fun occurrences(holiday: Holiday, from: LocalDate, count: Int): List<Occurrence> {
        if (count <= 0) return emptyList()
        val found = mutableListOf<Occurrence>()
        var year = from.year - 1
        var missed = 0
        // February 29 is missing for seven years around a non-leap century. Eight blank years and the rule has ended.
        while (found.size < count && missed < 8) {
            val date = holiday.occurrence(year)
            if (date == null) {
                missed += 1
            } else {
                missed = 0
                val block = holidayBlock(date, holiday.weekendSide)
                if (block.endInclusive >= from) found += Occurrence(holiday.key(year), date, block)
            }
            year += 1
        }
        return found
    }

    data class Skipped(val key: String, val holiday: Holiday, val date: LocalDate)

    /** Skipped keys whose block ends on or after [today], earliest first. An unknown id is left out. */
    fun skipped(holidays: List<Holiday>, skipped: Set<String>, today: LocalDate): List<Skipped> {
        val byId = holidays.associateBy { it.id }
        return skipped.mapNotNull { key ->
            val split = key.lastIndexOf(':')
            if (split <= 0) return@mapNotNull null
            val holiday = byId[key.substring(0, split)] ?: return@mapNotNull null
            val year = key.substring(split + 1).toIntOrNull() ?: return@mapNotNull null
            val date = holiday.occurrence(year) ?: return@mapNotNull null
            if (holidayBlock(date, holiday.weekendSide).endInclusive < today) return@mapNotNull null
            Skipped(key, holiday, date)
        }.sortedWith(compareBy({ it.date }, { it.key }))
    }
}

private fun gregorian(year: Int, month: Int, day: Int): LocalDate? {
    if (month !in 1..12) return null
    val length = Month.of(month).length(LocalDate.of(year, 1, 1).isLeapYear)
    if (day !in 1..length) return null
    return LocalDate.of(year, month, day)
}

private fun nthWeekday(year: Int, month: Int, weekday: Int, nth: Int): LocalDate? {
    if (month !in 1..12 || weekday !in 1..7 || (nth !in 1..4 && nth != -1)) return null
    val first = LocalDate.of(year, month, 1)
    val firstHit = first.plusDays(((weekday - first.dayOfWeek.value + 7) % 7).toLong())
    val date = if (nth == -1) {
        var cursor = firstHit
        while (cursor.plusWeeks(1).month == first.month) cursor = cursor.plusWeeks(1)
        cursor
    } else {
        firstHit.plusWeeks((nth - 1).toLong())
    }
    return date.takeIf { it.month == first.month }
}

private fun ordinal(n: Int) = "$n" + when (n) {
    1 -> "st"
    2 -> "nd"
    3 -> "rd"
    else -> "th"
}

private fun monthName(month: Int) = Month.of(month).getDisplayName(TextStyle.FULL, Locale.ENGLISH)

private fun weekdayName(iso: Int) = DayOfWeek.of(iso).getDisplayName(TextStyle.FULL, Locale.ENGLISH)
