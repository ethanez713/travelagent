package com.ezhou.travelagent.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.ezhou.travelagent.R
import java.time.LocalDate
import ledger.Actions
import ledger.BookingStatus
import ledger.Dashboard
import ledger.EditableField
import ledger.Filing
import ledger.Ledger
import ledger.ParseConfidence
import ledger.Reservation
import ledger.ReservationType
import ledger.RibbonPiece
import ledger.TripView
import ledger.endsBeforeStart
import ledger.name
import ledger.spanText
import ledger.textWithZone

@Composable
fun BookingScreen(reservation: Reservation, ledger: Ledger, dashboard: Dashboard, phone: Phone, act: Act, nav: Nav) {
    val today = Today
    val cities = PlaceNames
    val id = reservation.reservationId
    val name = reservation.name(cities)
    val shown = reservation.effective()
    val trips = dashboard.upcoming + dashboard.past
    val trip = trips.firstOrNull { it.trip.id == reservation.tripId && reservation.filing == Filing.FILED }
    val replacement = reservation.supersededBy?.let { by -> ledger.reservations.firstOrNull { it.reservationId == by } }
    var editing by remember { mutableStateOf<EditableField?>(null) }

    Column(Modifier.fillMaxSize()) {
        TopBar(name, nav.back) {
            Line(
                if (reservation.supersededBy != null) "Replaced" else shown.bookingStatus.label,
                Type.button,
                when {
                    reservation.supersededBy != null -> Colors.muted
                    shown.bookingStatus == BookingStatus.CONFIRMED -> Colors.ok
                    shown.bookingStatus == BookingStatus.CANCELLED -> Colors.gap
                    else -> Colors.soon
                },
                Modifier.padding(end = 10.dp),
            )
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (trip != null) SurroundingRibbon(trip, reservation, today)
            if (replacement != null) {
                ListRow(
                    "Replaced by ${replacement.name(cities)}",
                    icon = R.drawable.ic_repeat,
                    iconTint = Colors.muted,
                    onClick = { nav.booking(replacement.reservationId) },
                ) {
                    AppButton("Put back") {
                        act.undoable("$name put back", undo = { now, before -> Actions.refile(now, before, listOf(id)) }) {
                            Actions.unreplace(it, id)
                        }
                    }
                }
            }
            EditableField.entries.filter { it.isShownFor(shown) }.forEach { field ->
                FieldRow(
                    field.label(shown.type),
                    shown.valueOf(field, today),
                    edited = field in reservation.edits,
                ) { editing = field }
            }
            if (shown.parsed.travelers.isNotEmpty()) {
                FieldRow(if (shown.type == ReservationType.LODGING) "Guests" else "Travelers", shown.parsed.travelers.joinToString(", "))
            }
            if (reservation.filing.isSortable) TripRow(trip, act, nav, id)
            MailRow(reservation, phone)
            if (reservation.origin != null && reservation.edits.isNotEmpty()) EditedByYou(reservation, act)
        }
        if (reservation.filing.isSortable || reservation.edits.isNotEmpty()) {
            Row(
                Modifier.ruleAbove().padding(horizontal = Space.side, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (reservation.edits.isNotEmpty()) {
                    AppButton("Reset edits", Modifier.weight(1f), height = 40.dp) { act.resetEdits(id) }
                }
                if (reservation.filing.isSortable) {
                    AppButton("Not mine", Modifier.weight(1f), ButtonKind.DANGER, height = 40.dp) {
                        nav.back()
                        act.notMine(name, id)
                    }
                }
            }
        }
    }
    editing?.let { field -> FieldSheet(reservation, field, act) { editing = null } }
}

/** This booking and what comes just before and after it on the trip. */
@Composable
private fun SurroundingRibbon(trip: TripView, reservation: Reservation, today: LocalDate) {
    val cities = PlaceNames
    fun RibbonPiece.isThis() = when (this) {
        is RibbonPiece.Nights -> stay?.reservationId == reservation.reservationId
        is RibbonPiece.Ride -> legs.any { it.reservationId == reservation.reservationId }
        else -> false
    }
    val at = trip.ribbon.indexOfFirst { it.isThis() }
    if (at < 0) return
    val window = trip.ribbon.subList(maxOf(0, at - NEIGHBOURS), minOf(trip.ribbon.size, at + NEIGHBOURS + 1))
    Box(Modifier.padding(start = Space.side, end = Space.side, bottom = 9.dp)) {
        RibbonBar(window, RibbonKind.BOOKING) { piece ->
            when (piece) {
                is RibbonPiece.Nights -> {
                    val stay = piece.words(cities)
                    val out = piece.nights.last().plusDays(1)
                    if (!piece.isThis()) listOfNotNull(piece.city) + stay
                    else listOf(
                        "${reservation.name(cities)}, ${spanText(piece.nights.first(), out, today, weekdays = false)}",
                        reservation.name(cities),
                    ) + stay
                }
                is RibbonPiece.NoBed -> piece.dayWords()
                else -> emptyList()
            }
        }
    }
}

@Composable
private fun FieldRow(label: String, value: String, edited: Boolean = false, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().ruleAbove()
            .then(if (onClick == null) Modifier else Modifier.clickable(onClickLabel = "Edit", onClick = onClick))
            .heightIn(min = 40.dp).padding(horizontal = Space.side, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Line(label, Type.meta, Colors.muted, Modifier.width(96.dp), maxLines = 2)
        Line(value.ifBlank { "none" }, Type.value, if (value.isBlank()) Colors.muted else Colors.text, Modifier.weight(1f), maxLines = 3)
        if (edited) Tag("edited", Colors.link)
        if (onClick != null) Glyph(R.drawable.ic_pencil, Colors.faint, 14.dp)
    }
}

@Composable
private fun TripRow(trip: TripView?, act: Act, nav: Nav, id: String) {
    ListRow(
        trip?.title ?: "Not on a trip",
        icon = R.drawable.ic_luggage,
        iconTint = Colors.muted,
        minHeight = 48.dp,
        onClick = trip?.let { { nav.trip(it.key) } },
    ) {
        AppButton(if (trip == null) "Add to a trip" else "Move") { nav.open(AppSheet.ChooseTrip(id)) }
        if (trip != null) AppButton("Take off") { act.takeOff(trip.title, id) }
    }
}

@Composable
private fun MailRow(reservation: Reservation, phone: Phone) {
    val origin = reservation.origin
    val checked = reservation.parsed.parseConfidence != ParseConfidence.REVIEW
    ListRow(
        when {
            origin == null -> "Entered by hand"
            checked -> "Read from mail"
            else -> "Read from mail, check it"
        },
        meta = reservation.sourceText(Today),
        metaLines = 2,
        icon = if (origin == null) R.drawable.ic_pencil else R.drawable.ic_mail,
        iconTint = Colors.muted,
        minHeight = 48.dp,
    ) {
        if (origin != null) AppButton("Open mail") { phone.openLink(origin.link) }
    }
    Rule()
}

@Composable
private fun EditedByYou(reservation: Reservation, act: Act) {
    val today = Today
    val type = reservation.effective().type
    Section("Edited by you")
    reservation.edits.keys.sorted().forEach { field ->
        Row(
            Modifier.fillMaxWidth().padding(start = Space.side, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Line(field.label(type), Type.meta, Colors.muted, Modifier.width(96.dp))
            Line("mail says ${reservation.valueOf(field, today).ifBlank { "nothing" }}", Type.body, modifier = Modifier.weight(1f), maxLines = 2)
            TextAction("Reset", "Reset ${field.label(type)}") {
                act.edit("${field.label(type)} reset", reservation.reservationId, field, null)
            }
        }
    }
}

@Composable
private fun FieldSheet(reservation: Reservation, field: EditableField, act: Act, onDismiss: () -> Unit) {
    val id = reservation.reservationId
    val shown = reservation.effective()
    val label = field.label(shown.type)
    val today = Today
    fun save(value: String) {
        act { Actions.edit(it, id, field, value) }
        onDismiss()
    }
    when (field) {
        EditableField.TYPE -> ChoiceSheet(
            label, ReservationType.entries.map { it.label }, shown.type.ordinal,
            onPick = { save(ReservationType.entries[it].name) }, onDismiss = onDismiss,
        )
        EditableField.STATUS -> ChoiceSheet(
            label, BookingStatus.entries.map { it.label }, shown.bookingStatus.ordinal,
            onPick = { save(BookingStatus.entries[it].name) }, onDismiss = onDismiss,
        )
        EditableField.START, EditableField.END -> {
            val starting = field == EditableField.START
            DateTimeSheet(
                title = label,
                initial = if (starting) shown.start else shown.end,
                near = if (starting) shown.end else shown.start,
                defaultTimed = shown.type != ReservationType.LODGING,
                // The start can still be saved: moving a whole booking later has to begin with one of the two.
                problem = { picked ->
                    val reversed = if (starting) endsBeforeStart(shown.type, picked, shown.end) else endsBeforeStart(shown.type, shown.start, picked)
                    if (reversed) DateProblem("ends before it starts", blocks = !starting) else null
                },
                onDismiss = onDismiss,
            ) { act { ledger -> Actions.edit(ledger, id, field, it.render()) } }
        }
        else -> {
            var text by remember { mutableStateOf(shown.valueOf(field, today)) }
            Sheet(label, onDismiss, footer = { SheetButtons("Save", onCancel = onDismiss) { save(text.trim()) } }) {
                Field(
                    null, text, { text = it }, spoken = label, focused = true,
                    capitals = if (field == EditableField.CONFIRMATION) KeyboardCapitalization.Characters else KeyboardCapitalization.Sentences,
                )
            }
        }
    }
}

/** Only a ride or a rental has two places; anything else shows a second one when it has been given one. */
private fun EditableField.isShownFor(shown: Reservation): Boolean =
    this != EditableField.TO || shown.type.isLeg || shown.type == ReservationType.CAR || !shown.parsed.toName.isNullOrBlank()

private fun Reservation.valueOf(field: EditableField, today: LocalDate): String = when (field) {
    EditableField.TITLE -> parsed.title
    EditableField.TYPE -> parsed.type.label
    EditableField.STATUS -> parsed.bookingStatus.label
    EditableField.START -> parsed.start?.textWithZone(today).orEmpty()
    EditableField.END -> parsed.end?.textWithZone(today).orEmpty()
    EditableField.FROM -> parsed.fromName.orEmpty()
    EditableField.TO -> parsed.toName.orEmpty()
    EditableField.CONFIRMATION -> parsed.confirmation.orEmpty()
    EditableField.PROVIDER -> parsed.provider.orEmpty()
}

private const val NEIGHBOURS = 2
