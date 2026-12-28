package com.ezhou.travelagent.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import ledger.Actions
import ledger.BookingStatus
import ledger.EditableField
import ledger.ParseConfidence
import ledger.ParsedReservation
import ledger.ReservationType
import ledger.TripView
import ledger.UnreadMail
import ledger.WallTime
import ledger.endsBeforeStart
import ledger.spanText
import ledger.text

private enum class Picking { START, END, STAY }

/** A booking typed in, starting from what pasted text already gave, and settling [mail] when it came from one the app could not read. */
@Composable
fun BookingFormSheet(
    open: AppSheet.AddBooking,
    read: ParsedReservation?,
    trips: List<TripView>,
    mail: UnreadMail?,
    phone: Phone,
    act: Act,
    onDismiss: () -> Unit,
) {
    val today = Today
    var type by remember { mutableStateOf(read?.type ?: open.type) }
    var title by remember { mutableStateOf(read?.title ?: mail?.subject.orEmpty()) }
    var start by remember { mutableStateOf(read?.start ?: open.start) }
    var end by remember { mutableStateOf(read?.end ?: open.end) }
    var from by remember { mutableStateOf(read?.fromName.orEmpty()) }
    var to by remember { mutableStateOf(read?.toName.orEmpty()) }
    var confirmation by remember { mutableStateOf(read?.confirmation.orEmpty()) }
    var provider by remember { mutableStateOf(read?.provider.orEmpty()) }
    var trip by remember { mutableStateOf(open.trip) }
    var picking by remember { mutableStateOf<Picking?>(null) }
    val stay = type == ReservationType.LODGING
    val begins = start?.let { if (stay) WallTime.date(it.date, it.timezone) else it }
    val finishes = end?.let { if (stay) WallTime.date(it.date, it.timezone) else it }
    val reversed = endsBeforeStart(type, begins, finishes)

    fun save() {
        val parsed = ParsedReservation(
            type = type,
            bookingStatus = BookingStatus.CONFIRMED,
            title = title.trim(),
            provider = provider.trim().ifEmpty { null },
            confirmation = confirmation.trim().ifEmpty { null },
            start = begins,
            end = finishes,
            fromName = from.trim().ifEmpty { null },
            toName = to.trim().takeIf { it.isNotEmpty() && !stay },
            parseConfidence = ParseConfidence.MANUAL,
        )
        val chosen = trips.firstOrNull { it.key == trip }?.trip?.id
        act { Actions.addManual(it, parsed, chosen, mail?.messageKey) }
        onDismiss()
    }

    Sheet(
        "Add booking",
        onDismiss,
        subtitle = mail?.let { listOfNotNull(it.senderDomain, it.receivedAt.receivedText(today)).joinToString(", ") },
        header = { if (mail != null) AppButton("Open mail") { phone.openLink(mail.link) } },
        footer = { SheetButtons("Save", title.isNotBlank() && begins != null && !reversed, onDismiss, ::save) },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ENTERABLE.forEach { option -> IconTile(typeIcon(option), option.label, option == type) { type = option } }
        }
        Field("Title", title, { title = it }, placeholder = type.titleExample)
        if (stay) {
            Field("Where", from, { from = it }, placeholder = "City, optional", capitals = KeyboardCapitalization.Words)
            PickField(
                "Check-in to check-out", rangeText(begins?.date, finishes?.date, today), placeholder = "Choose dates",
                onClear = { start = null; end = null },
                error = if (reversed) "Ends before it starts" else null,
            ) { picking = Picking.STAY }
        } else {
            FieldPair(
                { Field(EditableField.FROM.label(type), from, { from = it }, it, "ORD", KeyboardCapitalization.Words) },
                { Field(EditableField.TO.label(type), to, { to = it }, it, "PDX", KeyboardCapitalization.Words) },
            )
            FieldPair(
                {
                    PickField(
                        EditableField.START.label(type), start?.text(today).orEmpty(), it, "Choose date",
                        onClear = { start = null },
                    ) { picking = Picking.START }
                },
                {
                    PickField(
                        EditableField.END.label(type), end?.text(today).orEmpty(), it, "optional",
                        error = if (reversed) "Ends before it starts" else null,
                        onClear = { end = null },
                    ) { picking = Picking.END }
                },
            )
        }
        FieldPair(
            { Field("Confirmation", confirmation, { confirmation = it }, it, "optional", KeyboardCapitalization.Characters) },
            { Field("Provider", provider, { provider = it }, it, "optional", KeyboardCapitalization.Words) },
        )
        if (trips.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Meta("Trip")
                val shape = RoundedCornerShape(Radius.control)
                Column(Modifier.fillMaxWidth().clip(shape).border(1.dp, Colors.line, shape)) {
                    trips.forEachIndexed { index, view ->
                        ChoiceRow(view.title, view.spanText(today), trip == view.key, index > 0, side = 11.dp) { trip = view.key }
                    }
                    ChoiceRow("Sort later", "stays in Mail", trip == null, side = 11.dp) { trip = null }
                }
            }
        }
        if (mail != null) {
            AppButton("Not a booking", Modifier.fillMaxWidth()) {
                act.dismissMail(mail.messageKey)
                onDismiss()
            }
        }
    }
    when (picking) {
        null -> Unit
        Picking.STAY -> DateRangeSheet(begins?.date, finishes?.date, onDismiss = { picking = null }) { checkIn, checkOut ->
            start = checkIn?.let { WallTime.date(it, start?.timezone) }
            end = checkOut?.let { WallTime.date(it, end?.timezone) }
        }
        Picking.START, Picking.END -> {
            val starting = picking == Picking.START
            DateTimeSheet(
                title = (if (starting) EditableField.START else EditableField.END).label(type),
                initial = if (starting) start else end,
                near = if (starting) end else start,
                defaultTimed = true,
                onDismiss = { picking = null },
            ) { if (starting) start = it else end = it }
        }
    }
}

/** Two fields side by side, level at the top when only one carries an error. */
@Composable
private fun FieldPair(first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        first(Modifier.weight(1f))
        second(Modifier.weight(1f))
    }
}

private val ENTERABLE = listOf(
    ReservationType.FLIGHT, ReservationType.RAIL, ReservationType.LODGING,
    ReservationType.CAR, ReservationType.BUS, ReservationType.FERRY,
)

private val ReservationType.titleExample: String
    get() = when (this) {
        ReservationType.LODGING -> "Hotel name"
        ReservationType.CAR -> "Avis"
        ReservationType.RAIL -> "Amtrak 9507"
        ReservationType.BUS, ReservationType.FERRY -> "Company, number"
        else -> "WN 8169"
    }
