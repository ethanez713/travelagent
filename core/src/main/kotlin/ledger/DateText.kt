package ledger

import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/**
 * A date or time as a person types it: `2027-03-12`, `3/12/2027`, `Mar 12`, `12 March 2027`,
 * each optionally followed by `09:30`, `9:30am` or `9pm`. Slashed dates read month first. A
 * date with no year is its next occurrence from today, because what gets entered is ahead.
 */
object DateText {

    fun date(text: String, today: LocalDate): LocalDate? = parseDate(text.trim(), today)

    fun wallTime(text: String, today: LocalDate): WallTime? {
        val trimmed = text.trim()
        val timed = TIMED.matchEntire(trimmed)
        if (timed != null) {
            val day = parseDate(timed.groupValues[1].trim().trimEnd(','), today)
            val time = parseTime(timed.groupValues[2])
            if (day != null && time != null) return WallTime.dateTime(day.atTime(time))
        }
        return parseDate(trimmed, today)?.let { WallTime.date(it) }
    }

    /** [picked] in the app's date style. A time the text already parses is left as typed. */
    fun keepingTime(text: String, picked: LocalDate): String {
        val time = typedTime(text.trim())
        val date = picked.usDate()
        return if (time == null) date else "$date $time"
    }

    private fun typedTime(text: String): String? {
        TIMED.matchEntire(text)?.groupValues?.get(2)?.trim()?.takeIf { parseTime(it) != null }?.let { return it }
        if (CLOCK.matchEntire(text) != null &&
            (':' in text || text.contains("am", ignoreCase = true) || text.contains("pm", ignoreCase = true)) &&
            parseTime(text) != null
        ) return text
        return null
    }

    private fun parseDate(text: String, today: LocalDate): LocalDate? {
        ISO.matchEntire(text)?.destructured?.let { (year, month, day) ->
            return dateOf(year.toInt(), month.toInt(), day.toInt())
        }
        SLASHED.matchEntire(text)?.destructured?.let { (month, day, year) ->
            return resolve(year, month.toInt(), day.toInt(), today)
        }
        MONTH_FIRST.matchEntire(text)?.destructured?.let { (month, day, year) ->
            return resolve(year, monthNamed(month) ?: return null, day.toInt(), today)
        }
        DAY_FIRST.matchEntire(text)?.destructured?.let { (day, month, year) ->
            return resolve(year, monthNamed(month) ?: return null, day.toInt(), today)
        }
        return null
    }

    private fun resolve(year: String, month: Int, day: Int, today: LocalDate): LocalDate? = when (year.length) {
        0 -> dateOf(today.year, month, day)?.let { if (it < today) dateOf(today.year + 1, month, day) else it }
        2 -> dateOf(2000 + year.toInt(), month, day)
        else -> dateOf(year.toInt(), month, day)
    }

    /** Null for a day the month does not have, rather than the nearest one it does. */
    private fun dateOf(year: Int, month: Int, day: Int): LocalDate? =
        runCatching { LocalDate.of(year, month, day) }.getOrNull()

    private fun monthNamed(text: String): Int? {
        val wanted = text.trimEnd('.').lowercase(Locale.ROOT)
        if (wanted.length < 3) return null
        return Month.entries.firstOrNull {
            it.getDisplayName(TextStyle.FULL, Locale.ENGLISH).lowercase(Locale.ROOT).startsWith(wanted)
        }?.value
    }

    private fun parseTime(text: String): LocalTime? {
        val (hourText, minuteText, half) = CLOCK.matchEntire(text.trim())?.destructured ?: return null
        val minute = minuteText.ifEmpty { "0" }.toInt()
        var hour = hourText.toInt()
        when (half.lowercase(Locale.ROOT)) {
            "am" -> if (hour == 12) hour = 0 else if (hour > 12) return null
            "pm" -> if (hour < 12) hour += 12 else if (hour > 12) return null
        }
        return runCatching { LocalTime.of(hour, minute) }.getOrNull()
    }

    private val ISO = Regex("""(\d{4})-(\d{1,2})-(\d{1,2})""")
    private val SLASHED = Regex("""(\d{1,2})/(\d{1,2})(?:/(\d{2}|\d{4}))?""")
    private val MONTH_FIRST = Regex("""([A-Za-z]{3,9}\.?)\s+(\d{1,2})(?:st|nd|rd|th)?(?:,?\s+(\d{4}))?""")
    private val DAY_FIRST = Regex("""(\d{1,2})(?:st|nd|rd|th)?\s+([A-Za-z]{3,9}\.?)(?:,?\s+(\d{4}))?""")
    // A time needs a colon or am/pm, so the 12 of `Mar 12` is never read as noon.
    private val TIMED = Regex("""(.+?)(?:T|\s+at\s+|,?\s+)(\d{1,2}:\d{2}\s*(?:[AaPp][Mm])?|\d{1,2}\s*[AaPp][Mm])""")
    private val CLOCK = Regex("""(\d{1,2})(?::(\d{2}))?\s*([AaPp][Mm])?""")
}
