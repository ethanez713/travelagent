package com.ezhou.travelagent.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardCapitalization
import java.time.LocalDate
import ledger.BookingStatus
import ledger.EditableField
import ledger.Reservation
import ledger.ReservationType
import ledger.endsBeforeStart
import ledger.name
import ledger.textWithZone

/** Changes one field of a booking, by the control its kind of value needs. */
@Composable
fun FieldSheet(
    reservation: Reservation,
    field: EditableField,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    timeWanted: Boolean = false,
) {
    val shown = reservation.effective()
    val label = field.label(shown.type)
    val today = Today
    fun save(value: String) {
        onSave(value)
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
                timeWanted = timeWanted,
                // The start can still be saved: moving a whole booking later has to begin with one of the two.
                problem = { picked ->
                    val reversed = if (starting) endsBeforeStart(shown.type, picked, shown.end) else endsBeforeStart(shown.type, shown.start, picked)
                    if (reversed) DateProblem("ends before it starts", blocks = !starting) else null
                },
                onDismiss = onDismiss,
            ) { onSave(it.render()) }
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
fun EditableField.isShownFor(shown: Reservation): Boolean =
    this != EditableField.TO || shown.type.isLeg || shown.type == ReservationType.CAR || !shown.parsed.toName.isNullOrBlank()

fun Reservation.valueOf(field: EditableField, today: LocalDate): String = when (field) {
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
