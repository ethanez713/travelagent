package com.ezhou.travelagent.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.ezhou.travelagent.R
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import ledger.Cities
import ledger.EditableField
import ledger.ParseConfidence
import ledger.Reservation
import ledger.ReservationType
import ledger.name
import ledger.route
import ledger.service
import ledger.stayCity
import ledger.textWithZone

/** One thing the app read, and which of its [fields] you may have corrected. */
data class Fact(val label: String, val value: String, val fields: Set<EditableField> = emptySet(), val copies: Boolean = false)

fun Reservation.facts(today: LocalDate, cities: Cities): List<Fact> {
    val shown = effective()
    val parsed = shown.parsed
    val type = shown.type
    val stay = type == ReservationType.LODGING
    val ridden = type.isLeg || type == ReservationType.CAR
    fun plain(field: EditableField, value: String?) = Fact(field.label(type), value.orEmpty(), setOf(field))
    return listOfNotNull(
        plain(EditableField.START, parsed.start?.textWithZone(today)),
        plain(EditableField.END, parsed.end?.textWithZone(today)).takeIf { ridden || stay || it.value.isNotEmpty() },
        when {
            type.isLeg -> Fact(
                type.label, listOfNotNull(service, route).joinToString(", "), setOf(EditableField.FROM, EditableField.TO),
            )
            type == ReservationType.CAR -> plain(EditableField.FROM, parsed.fromName)
            else -> Fact("Where", placeText(cities), setOf(EditableField.FROM, EditableField.TO))
        },
        plain(EditableField.TO, parsed.toName).takeIf { type == ReservationType.CAR },
        plain(EditableField.CONFIRMATION, parsed.confirmation).copy(copies = true),
        Fact(if (stay) "Booked through" else "Booked with", parsed.provider.orEmpty(), setOf(EditableField.PROVIDER)),
        Fact(if (stay) "Guests" else "Travelers", parsed.travelers.joinToString(", ")).takeIf { it.value.isNotEmpty() },
    )
}

/** `Porto, 3 nights`: the place without the name that already heads the page. */
private fun Reservation.placeText(cities: Cities): String {
    val shown = effective()
    val place = listOfNotNull(shown.parsed.fromName, shown.parsed.toName).joinToString(", ").trim()
    val beside = place.removePrefix(name(cities)).trim(',', ' ')
    val nights = shown.takeIf { it.type == ReservationType.LODGING }?.dateSpan
        ?.let { ChronoUnit.DAYS.between(it.start, it.endInclusive).toInt() }?.takeIf { it > 0 }
    return listOfNotNull(beside.ifEmpty { shown.stayCity(cities) }, nights?.let(::nights)).joinToString(", ")
}

/** Two facts to a line. An edited one opens [onCorrect], where it can be reset. */
@Composable
fun FactBlock(reservation: Reservation, onCorrect: () -> Unit) {
    val facts = reservation.facts(Today, PlaceNames)
    val shown = facts.flatMap { it.fields }.toSet()
    val elsewhere = reservation.edits.keys.filter { it !in shown }.sorted()
    val type = reservation.effective().type
    Column(Modifier.padding(start = Space.side, end = Space.side, bottom = 6.dp)) {
        facts.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { fact ->
                    FactCell(fact, reservation.edits.keys.any { it in fact.fields }, onCorrect, Modifier.weight(1f))
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (elsewhere.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = "Correct a detail", onClick = onCorrect).heightIn(min = Space.touch),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) { elsewhere.forEach { Tag("${it.label(type)} edited", Colors.link) } }
        }
        when {
            reservation.origin == null -> Meta("Added by you", Modifier.padding(vertical = 4.dp))
            reservation.parsed.parseConfidence == ParseConfidence.REVIEW ->
                Meta("Read from the mail, check it", Modifier.padding(vertical = 4.dp), Colors.soon)
        }
    }
}

@Composable
private fun FactCell(fact: Fact, edited: Boolean, onCorrect: () -> Unit, modifier: Modifier) {
    val clipboard = LocalClipboardManager.current
    val copies = fact.copies && fact.value.isNotBlank()
    val tap = when {
        edited -> Modifier.clickable(onClickLabel = "Correct a detail", onClick = onCorrect)
        copies -> Modifier.clickable(onClickLabel = "Copy", role = Role.Button) { clipboard.setText(AnnotatedString(fact.value)) }
        else -> Modifier.semantics(mergeDescendants = true) {}
    }
    Column(modifier.then(tap).heightIn(min = Space.touch).padding(vertical = 3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Line(fact.label, Type.tiny, Colors.muted)
            if (edited) Tag("edited", Colors.link)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Line(
                fact.value.ifBlank { "none" }, Type.row, if (fact.value.isBlank()) Colors.muted else Colors.text,
                Modifier.weight(1f, fill = false), maxLines = 4,
            )
            if (copies) Glyph(R.drawable.ic_copy, Colors.muted, 14.dp)
        }
    }
}
