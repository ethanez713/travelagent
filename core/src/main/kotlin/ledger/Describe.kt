package ledger

import java.util.Locale

/**
 * One line naming a booking for a person — carrier or provider, number, route, date. Never a
 * confirmation code, natural key or message id: these lines land on shared screens and in chat
 * transcripts.
 */
fun Reservation.oneLine(): String {
    val parsed = effective().parsed
    val who = listOfNotNull(
        parsed.carrierCode?.trim()?.takeIf { it.isNotEmpty() }
            ?: parsed.provider?.trim()?.takeIf { it.isNotEmpty() },
        parsed.serviceNumber?.trim()?.takeIf { it.isNotEmpty() },
    ).joinToString(" ")
    val from = shortPlace(parsed.fromName)
    val to = shortPlace(parsed.toName)
    val route = if (from != null && to != null) "$from→$to" else from ?: to
    val date = (parsed.start ?: parsed.end)?.date?.toString()
    return listOfNotNull(who.takeIf { it.isNotEmpty() }, route, date)
        .joinToString(" ")
        .ifBlank { parsed.type.wire }
}

val ChecklistItem.label: String
    get() = when (this) {
        ChecklistItem.GETTING_THERE -> "getting there"
        ChecklistItem.GETTING_BACK -> "getting back"
        ChecklistItem.BEDS -> "a bed every night"
        ChecklistItem.CONNECTIONS -> "connections"
        ChecklistItem.GETTING_AROUND -> "getting around"
    }

/** `Tokyo Narita (NRT)` → `NRT`; `New York, NY - Moynihan Train Hall` → `New York, NY`. */
private fun shortPlace(name: String?): String? {
    val text = name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    CODE.find(text)?.groupValues?.get(1)?.let { return it.uppercase(Locale.ROOT) }
    if (text.length == 3 && text.all { it.isLetter() }) return text.uppercase(Locale.ROOT)
    return text.substringBefore(" - ").trim()
}

private val CODE = Regex("""\(([A-Za-z]{3})\)""")
