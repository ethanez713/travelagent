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
    var note by remember { mutableStateOf("") }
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
                Field("How it is handled", note, { note = it }, placeholder = "Staying with family")
                AppButton("Mark handled", Modifier.fillMaxWidth()) {
                    val text = note.trim().takeIf { it.isNotEmpty() }
                    act {
                        Actions.mark(it, tripId, standard, Mark(Mark.Kind.HANDLED, text, coversFor(standard, item, previous)))
                    }
                    onDismiss()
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

/** Creates a trip, edits a stored one, or plans a [draft]. */
@Composable
fun TripFormSheet(
    existing: Trip?,
    act: Act,
    draft: Boolean = false,
    shownTitle: String? = null,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(shownTitle ?: existing?.name.orEmpty()) }
    var from by remember { mutableStateOf(existing?.plannedStart) }
    var to by remember { mutableStateOf(existing?.plannedEnd) }
    var destination by remember { mutableStateOf(existing?.destination.orEmpty()) }
    var picking by remember { mutableStateOf(false) }
    fun save(asDraft: Boolean) {
        val where = destination.trim().takeIf { it.isNotEmpty() }
        val entered = name.trim()
        // Storing the shown title would freeze an app-given name, which is recomputed from the bookings.
        val keptName = if (existing != null && entered == shownTitle) existing.name else entered
        act { ledger ->
            val edited = existing?.copy(name = keptName, plannedStart = from, plannedEnd = to, destination = where)
            when {
                edited == null -> Actions.createTrip(ledger, keptName, from, to, where, draft = asDraft)
                // A holiday draft is not in the ledger yet, so updateTrip would leave it unstored.
                draft -> Actions.planDraft(ledger, edited, keepDraft = asDraft)
                else -> Actions.updateTrip(ledger, edited)
            }
        }
        onDismiss()
    }
    Sheet(
        when {
            draft -> "Plan ${existing?.name.orEmpty()}"
            existing == null -> "New trip"
            else -> "Edit trip"
        },
        onDismiss,
    ) {
        Field("Name", name, { name = it }, placeholder = "Thanksgiving in Portland")
        PickField(
            "Dates",
            usDateSpan(from, to),
            "Choose dates",
            null,
            onClick = { picking = true },
            onClear = { from = null; to = null },
        )
        Field("Destination", destination, { destination = it }, placeholder = "Optional")
        AppButton(
            "Save",
            Modifier.fillMaxWidth(),
            ButtonKind.PRIMARY,
            enabled = name.isNotBlank(),
        ) { save(asDraft = false) }
        if (existing == null || draft) {
            AppButton("Save as draft", Modifier.fillMaxWidth(), enabled = name.isNotBlank()) { save(asDraft = true) }
        }
    }
    if (picking) {
        DateRangeSheet(from, to, onDismiss = { picking = false }) { start, end ->
            from = start
            to = end
        }
    }
}

/** The bookings waiting to join a trip. Filing a draft plans it first, so the trip id names a stored trip. */
@Composable
fun PendingSheet(view: TripView, act: Act, onDismiss: () -> Unit) {
    val trip = view.trip
    Sheet("Add to ${view.title}", onDismiss) {
        view.pending.forEach { booking ->
            ListRow(
                title = booking.headline(),
                leading = { Glyph(typeIcon(booking.effective().type)) },
                meta = booking.usWhen(),
                trailing = { Text("Add", style = Ink.type.control, color = Ink.colors.textAccent) },
                onClick = {
                    act { ledger ->
                        val ready = if (view.draft) Actions.planDraft(ledger, trip) else ledger
                        Actions.file(ready, booking.reservationId, trip.id)
                    }
                },
            )
        }
        if (view.pending.size > 1) {
            AppButton("Add all ${view.pending.size}", Modifier.fillMaxWidth(), ButtonKind.PRIMARY) {
                val ids = view.pending.map { it.reservationId }
                act { ledger ->
                    val ready = if (view.draft) Actions.planDraft(ledger, trip) else ledger
                    ids.fold(ready) { next, id -> Actions.file(next, id, trip.id) }
                }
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
                            else {
                                val ready = if (item.proposedIsDraft) Actions.planDraft(ledger, proposed) else ledger
                                Actions.file(ready, id, proposed.id)
                            }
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
                ListRow(view.title, trailing = { Value(view.usDateLine()) }) {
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
