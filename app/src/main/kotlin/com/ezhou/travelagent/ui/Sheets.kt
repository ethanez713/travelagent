package com.ezhou.travelagent.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import ledger.Actions
import ledger.ChecklistItem
import ledger.InboxItem
import ledger.ItemResult
import ledger.Mark
import ledger.Reservation
import ledger.ReservationType
import ledger.Trip
import ledger.TripView
import ledger.because
import ledger.brief
import ledger.coversFor
import ledger.displayName
import ledger.headline
import ledger.settledLine
import ledger.standing
import ledger.title
import ledger.usDate
import ledger.usDateLine
import ledger.usWhen

@Composable
fun BookingRow(
    reservation: Reservation,
    meta: String? = reservation.usWhen(),
    outside: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val standing = reservation.standing
    ListRow(
        title = reservation.headline(),
        leading = { Glyph(typeIcon(reservation.effective().type)) },
        meta = meta,
        trailing = if (onClick != null || standing != null || outside) ({
            if (standing != null) Tag(standing)
            if (outside) Tag("outside trip dates")
            if (onClick != null) Chevron()
        }) else null,
        titleColor = if (standing == null) Ink.colors.body else Ink.colors.faint,
        onClick = onClick,
    )
}

/** What one checklist item needs, and the ways to settle it. A suggested trip has no marks to hold. */
@Composable
fun ItemSheet(
    view: TripView,
    item: ItemResult,
    act: Act,
    onBooking: (String) -> Unit,
    /** Opens the booking form on the kind of booking that would settle [item]. */
    onAdd: (ReservationType) -> Unit,
    onDismiss: () -> Unit,
) {
    val tripId = view.trip.id
    val standard = item.item
    val previous = standard?.let { view.trip.marks[it] }
    var note by remember { mutableStateOf<String?>(null) }
    Sheet(item.title, onDismiss) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sibling)) {
            StateMark(item.state)
            Text(
                when {
                    item.isOpen && standard != null -> item.brief
                    item.isOpen -> "not done"
                    else -> item.because ?: "done"
                },
                style = Ink.type.body,
                color = Ink.colors.body,
            )
        }
        item.evidence.forEach { booking -> BookingRow(booking) { onBooking(booking.reservationId) } }
        when {
            view.suggested -> Text("Keep this trip to rule an item out.", style = Ink.type.bodySmall, color = Ink.colors.muted)
            standard == null -> {
                AppButton(if (item.isOpen) "Mark done" else "Mark not done", Modifier.fillMaxWidth()) {
                    act { Actions.setCustomItem(it, tripId, item.id, item.isOpen) }
                    onDismiss()
                }
                AppButton("Remove", Modifier.fillMaxWidth()) {
                    act { Actions.removeCustomItem(it, tripId, item.id) }
                    onDismiss()
                }
            }
            item.isMarked -> AppButton("Undo", Modifier.fillMaxWidth()) {
                act { Actions.mark(it, tripId, standard, null) }
                onDismiss()
            }
            item.isOpen -> {
                val partial = previous?.takeIf { it.covers.isNotEmpty() }
                if (partial != null) {
                    Text(settledLine(standard, partial), style = Ink.type.bodySmall, color = Ink.colors.muted)
                }
                if (note == null) {
                    if (partial != null) {
                        AppButton("Undo", Modifier.fillMaxWidth()) {
                            act { Actions.mark(it, tripId, standard, null) }
                            onDismiss()
                        }
                    }
                    AppButton("Add a booking", Modifier.fillMaxWidth(), ButtonKind.PRIMARY) { onAdd(standard.settledBy) }
                    AppButton("Not needed", Modifier.fillMaxWidth()) {
                        act { Actions.mark(it, tripId, standard, Mark(Mark.Kind.NOT_NEEDED, covers = coversFor(standard, item, previous))) }
                        onDismiss()
                    }
                    AppButton("Handled…", Modifier.fillMaxWidth()) { note = "" }
                } else {
                    Field("How it is handled", note.orEmpty(), { note = it }, placeholder = "Staying with family")
                    AppButton("Save", Modifier.fillMaxWidth(), ButtonKind.PRIMARY) {
                        val text = note?.trim()?.takeIf { it.isNotEmpty() }
                        act {
                            Actions.mark(it, tripId, standard, Mark(Mark.Kind.HANDLED, text, coversFor(standard, item, previous)))
                        }
                        onDismiss()
                    }
                }
            }
        }
    }
}

private val ChecklistItem.settledBy: ReservationType
    get() = when (this) {
        ChecklistItem.BEDS -> ReservationType.LODGING
        ChecklistItem.GETTING_AROUND -> ReservationType.CAR
        ChecklistItem.GETTING_THERE, ChecklistItem.GETTING_BACK, ChecklistItem.CONNECTIONS -> ReservationType.FLIGHT
    }

/** Creates a trip, or with [existing] edits it. */
@Composable
fun TripFormSheet(existing: Trip?, act: Act, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var start by remember { mutableStateOf(existing?.plannedStart?.usDate().orEmpty()) }
    var end by remember { mutableStateOf(existing?.plannedEnd?.usDate().orEmpty()) }
    var destination by remember { mutableStateOf(existing?.destination.orEmpty()) }
    var picking by remember { mutableStateOf<TripDate?>(null) }
    val from = parseDate(start)
    val to = parseDate(end)
    val startOk = start.isBlank() || from != null
    val endOk = end.isBlank() || to != null
    val ordered = from == null || to == null || to >= from
    Sheet(if (existing == null) "New trip" else "Edit trip", onDismiss) {
        Field("Name", name, { name = it }, placeholder = "Thanksgiving in Portland")
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sibling)) {
            Field(
                "Start", start, { start = it }, Modifier.weight(1f), mono = true, placeholder = DATE_HINT,
                error = if (startOk) null else DATE_ERROR, reading = from?.spoken(),
                trailing = { DateButton { picking = TripDate.START } },
            )
            Field(
                "End", end, { end = it }, Modifier.weight(1f), mono = true, placeholder = DATE_HINT,
                error = if (!endOk) DATE_ERROR else if (!ordered) "Ends before it starts" else null, reading = to?.spoken(),
                trailing = { DateButton { picking = TripDate.END } },
            )
        }
        Field("Destination", destination, { destination = it }, placeholder = "Optional")
        AppButton(
            "Save",
            Modifier.fillMaxWidth(),
            ButtonKind.PRIMARY,
            enabled = name.isNotBlank() && startOk && endOk && ordered,
        ) {
            val where = destination.trim().takeIf { it.isNotEmpty() }
            act { ledger ->
                if (existing == null) Actions.createTrip(ledger, name.trim(), from, to, where)
                else Actions.updateTrip(
                    ledger,
                    existing.copy(name = name.trim(), plannedStart = from, plannedEnd = to, destination = where),
                )
            }
            onDismiss()
        }
    }
    picking?.let { target ->
        val current = if (target == TripDate.START) start else end
        DateSheet(typedDate(current), onDismiss = { picking = null }) { day ->
            val written = day.usDate()
            if (target == TripDate.START) start = written else end = written
        }
    }
}

private enum class TripDate { START, END }

/** The bookings waiting to join a stored trip. */
@Composable
fun PendingSheet(view: TripView, act: Act, onDismiss: () -> Unit) {
    val tripId = view.trip.id
    Sheet("Add to ${view.trip.displayName}", onDismiss) {
        view.pending.forEach { booking ->
            ListRow(
                title = booking.headline(),
                leading = { Glyph(typeIcon(booking.effective().type)) },
                meta = booking.usWhen(),
                trailing = { Text("Add", style = Ink.type.control, color = Ink.colors.textAccent) },
                onClick = { act { Actions.file(it, booking.reservationId, tripId) } },
            )
        }
        if (view.pending.size > 1) {
            AppButton("Add all ${view.pending.size}", Modifier.fillMaxWidth(), ButtonKind.PRIMARY) {
                val ids = view.pending.map { it.reservationId }
                act { ledger -> ids.fold(ledger) { next, id -> Actions.file(next, id, tripId) } }
                onDismiss()
            }
        }
    }
}

private enum class SortStep { CHOOSE, OTHER_TRIP, NEW_TRIP }

/** Files one unfiled booking, or settles a change between two. */
@Composable
fun SortSheet(
    item: InboxItem,
    trips: List<TripView>,
    suggestionFor: (Trip) -> TripView?,
    act: Act,
    onBooking: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    when (item) {
        is InboxItem.Change -> Sheet("Is this a change?", onDismiss) {
            Eyebrow("Older")
            BookingRow(item.older) { onBooking(item.older.reservationId) }
            Eyebrow("Newer")
            BookingRow(item.newer) { onBooking(item.newer.reservationId) }
            AppButton("Replace the older one", Modifier.fillMaxWidth(), ButtonKind.PRIMARY) {
                act { Actions.replace(it, item.older.reservationId, item.newer.reservationId) }
                onDismiss()
            }
            AppButton("Keep both", Modifier.fillMaxWidth()) {
                act { Actions.keepApart(it, item.older.reservationId, item.newer.reservationId) }
                onDismiss()
            }
        }
        is InboxItem.File -> FileSheet(item, trips, suggestionFor, act, onBooking, onDismiss)
    }
}

@Composable
private fun FileSheet(
    item: InboxItem.File,
    trips: List<TripView>,
    suggestionFor: (Trip) -> TripView?,
    act: Act,
    onBooking: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val id = item.reservation.reservationId
    var step by remember { mutableStateOf(SortStep.CHOOSE) }
    var name by remember { mutableStateOf("") }
    Sheet(item.reservation.headline(), onDismiss) {
        Value(item.reservation.usWhen())
        when (step) {
            SortStep.CHOOSE -> {
                val proposed = item.proposed
                if (proposed != null) {
                    val suggested = if (item.proposedIsSuggested) suggestionFor(proposed) else null
                    AppButton(
                        if (suggested != null) "Keep as new trip · ${proposed.displayName}" else "Add to ${proposed.name}",
                        Modifier.fillMaxWidth(),
                        ButtonKind.PRIMARY,
                    ) {
                        act { ledger ->
                            if (suggested != null) Actions.acceptSuggestion(ledger, suggested.suggestion())
                            else Actions.file(ledger, id, proposed.id)
                        }
                        onDismiss()
                    }
                }
                if (trips.isNotEmpty()) ListRow("Other trip…", trailing = { Chevron() }) { step = SortStep.OTHER_TRIP }
                ListRow("New trip…", trailing = { Chevron() }) { step = SortStep.NEW_TRIP }
                ListRow("View booking", trailing = { Chevron() }) { onBooking(id) }
                AppButton("Not mine", Modifier.fillMaxWidth(), ButtonKind.DANGER) {
                    act { Actions.notMine(it, id) }
                    onDismiss()
                }
            }
            SortStep.OTHER_TRIP -> trips.forEach { view ->
                ListRow(view.trip.displayName, trailing = { Value(view.usDateLine()) }) {
                    act { Actions.file(it, id, view.trip.id) }
                    onDismiss()
                }
            }
            SortStep.NEW_TRIP -> {
                Field("Trip name", name, { name = it }, placeholder = "Trieste")
                AppButton("Create and add", Modifier.fillMaxWidth(), ButtonKind.PRIMARY, enabled = name.isNotBlank()) {
                    act { Actions.fileAsNewTrip(it, listOf(id), name.trim()) }
                    onDismiss()
                }
            }
        }
    }
}

const val DATE_HINT = "11/21/26"
