package extract

import ledger.Precision
import ledger.WallTime
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

data class ICalProperty(
    val name: String,
    val parameters: Map<String, String>,
    val value: String,
)

data class VEvent(val properties: List<ICalProperty>) {
    fun property(name: String): ICalProperty? =
        properties.firstOrNull { it.name.equals(name, ignoreCase = true) }

    fun text(name: String): String? = property(name)?.value?.takeIf { it.isNotBlank() }
}

/**
 * The subset of RFC 5545 that a booking confirmation actually uses. ical4j is far too heavy for
 * this (SPEC.md S3 L2), and the parts that matter are line unfolding, property parameters, text
 * escaping and the three date forms.
 */
object ICalendar {

    private val DATE = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val DATE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    fun events(content: String): List<VEvent> {
        val events = mutableListOf<VEvent>()
        var current: MutableList<ICalProperty>? = null

        for (line in unfold(content)) {
            when {
                line.equals("BEGIN:VEVENT", ignoreCase = true) -> current = mutableListOf()
                line.equals("END:VEVENT", ignoreCase = true) -> {
                    current?.let { events += VEvent(it) }
                    current = null
                }
                else -> current?.let { properties -> parse(line)?.let { properties += it } }
            }
        }
        return events
    }

    /**
     * A content line longer than 75 octets is split and continued with a leading space or tab,
     * so any value over that length is corrupt until the folds are removed.
     */
    private fun unfold(content: String): List<String> =
        content.replace("\r\n", "\n")
            .replace("\r", "\n")
            .replace(Regex("\n[ \t]"), "")
            .lines()
            .filter { it.isNotBlank() }

    private fun parse(line: String): ICalProperty? {
        val colon = unquotedIndexOf(line, ':') ?: return null
        val head = line.substring(0, colon)
        val value = unescape(line.substring(colon + 1))

        val parts = splitUnquoted(head, ';')
        val name = parts.firstOrNull()?.trim().orEmpty()
        if (name.isEmpty()) return null

        val parameters = parts.drop(1).mapNotNull { part ->
            val equals = part.indexOf('=')
            if (equals <= 0) null
            else part.substring(0, equals).trim().uppercase() to
                part.substring(equals + 1).trim().removeSurrounding("\"")
        }.toMap()

        return ICalProperty(name.uppercase(), parameters, value)
    }

    private fun unquotedIndexOf(text: String, target: Char): Int? {
        var quoted = false
        text.forEachIndexed { index, c ->
            when {
                c == '"' -> quoted = !quoted
                c == target && !quoted -> return index
            }
        }
        return null
    }

    private fun splitUnquoted(text: String, separator: Char): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var quoted = false
        for (c in text) {
            when {
                c == '"' -> { quoted = !quoted; current.append(c) }
                c == separator && !quoted -> { parts += current.toString(); current.clear() }
                else -> current.append(c)
            }
        }
        parts += current.toString()
        return parts
    }

    private fun unescape(value: String): String {
        val out = StringBuilder()
        var index = 0
        while (index < value.length) {
            val c = value[index]
            if (c == '\\' && index + 1 < value.length) {
                when (val next = value[index + 1]) {
                    'n', 'N' -> out.append('\n')
                    '\\', ',', ';' -> out.append(next)
                    else -> { out.append(c); out.append(next) }
                }
                index += 2
            } else {
                out.append(c); index++
            }
        }
        return out.toString()
    }

    /**
     * `TZID` is the one place in this whole pipeline that hands over a real IANA zone name, so a
     * calendar-derived time is better specified than anything L1 recovers from an ISO offset.
     */
    fun time(property: ICalProperty?): WallTime? {
        val raw = property?.value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val zone = property.parameters["TZID"]?.takeIf { it.isNotBlank() }

        if (property.parameters["VALUE"].equals("DATE", ignoreCase = true) || raw.length == 8) {
            return runCatching { WallTime.date(LocalDate.parse(raw, DATE), zone) }.getOrNull()
        }
        if (raw.endsWith("Z")) {
            return runCatching {
                WallTime(LocalDateTime.parse(raw.dropLast(1), DATE_TIME), Precision.DATETIME, "UTC")
            }.getOrNull()
        }
        return runCatching {
            WallTime(LocalDateTime.parse(raw, DATE_TIME), Precision.DATETIME, zone)
        }.getOrNull()
    }
}
