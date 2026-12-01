package com.ezhou.travelagent.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ezhou.travelagent.R
import ledger.Actions
import ledger.Reservation
import ledger.ReservationType
import ledger.TripView
import ledger.because
import ledger.brief
import ledger.headline
import ledger.longDateLine
import ledger.outsideTrip
import ledger.standing
import ledger.title
import ledger.usWhen

private sealed interface TripSheet {
    data class Item(val item: String) : TripSheet
    data object Menu : TripSheet
    data object SuggestionMenu : TripSheet
    data object KeepNamed : TripSheet
    data object Plan : TripSheet
    data object Edit : TripSheet
    data object Rename : TripSheet
    data object AddItem : TripSheet
    data class AddBooking(val startAs: ReservationType) : TripSheet
}

@Composable
fun TripScreen(
    view: TripView,
    act: Act,
    onBack: () -> Unit,
    onBooking: (String) -> Unit,
) {
    val tripId = view.trip.id
    val stored = !view.suggested
    var sheet by remember { mutableStateOf<TripSheet?>(null) }
    var alsoOpen by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopBar(
            view.title,
            onBack,
            onTitle = {
                sheet = when {
                    view.suggested -> TripSheet.KeepNamed
                    view.draft -> TripSheet.Plan
                    else -> TripSheet.Rename
                }
            },
        ) {
            if (!view.draft) IconAction(R.drawable.ic_ellipsis, "Trip actions") {
                sheet = if (view.suggested) TripSheet.SuggestionMenu else TripSheet.Menu
            }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(Space.sibling),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
                    Value(view.longDateLine(), Ink.colors.body)
                    val facts = listOfNotNull(
                        view.trip.destination?.takeIf { it.isNotBlank() },
                        if (!view.draft && view.total > 0) "${view.done} of ${view.total} steps done" else null,
                        if (view.suggested) "suggested from your bookings" else null,
                        if (!view.draft) null
                        else if (view.trip.holiday != null) "Draft for ${view.trip.name}"
                        else "draft",
                    )
                    if (facts.isNotEmpty()) Value(facts.joinToString(" · "))
                }
            }
            if (view.suggested) {
                item {
                    AppButton("Keep this trip", Modifier.fillMaxWidth(), ButtonKind.PRIMARY) {
                        act { Actions.acceptSuggestion(it, view.suggestion()) }
                    }
                }
            }
            if (view.draft) {
                item {
                    AppButton("Plan trip", Modifier.fillMaxWidth(), ButtonKind.PRIMARY) { sheet = TripSheet.Plan }
                }
                item {
                    val skip = if (view.trip.holiday != null) "Skip this year" else "Discard draft"
                    AppButton(skip, Modifier.fillMaxWidth()) {
                        act { Actions.skipDraft(it, view.trip) }
                        onBack()
                    }
                }
            }

            if (!view.draft) item { Eyebrow("Checklist") }
            if (!view.draft) item {
                PaperCard(tentative = view.suggested) {
                    if (view.checklist.items.isEmpty()) {
                        Text("Add dates or a booking to start the checklist.", style = Ink.type.bodySmall, color = Ink.colors.muted)
                    }
                    view.checklist.items.forEach { item ->
                        ListRow(
                            title = item.title,
                            leading = { StateMark(item.state) },
                            meta = item.because,
                            trailing = if (item.isOpen && item.item != null) {
                                { Value(item.brief, modifier = Modifier.widthIn(max = 190.dp)) }
                            } else null,
                            onClick = { sheet = TripSheet.Item(item.id) },
                        )
                    }
                    if (stored) {
                        ListRow(
                            title = "Add item",
                            leading = { Glyph(R.drawable.ic_plus, Ink.colors.textAccent) },
                            titleColor = Ink.colors.textAccent,
                            onClick = { sheet = TripSheet.AddItem },
                        )
                    }
                }
            }

            if (stored && view.pending.isNotEmpty()) {
                item { Eyebrow("To add", view.pending.size) }
                item {
                    PaperCard(tentative = true) {
                        view.pending.forEach { booking ->
                            ListRow(
                                title = booking.headline(),
                                leading = { Glyph(typeIcon(booking.effective().type)) },
                                meta = booking.usWhen(),
                                trailing = {
                                    if (booking.outsideTrip(view.start, view.end)) Tag("outside trip dates")
                                    Text("Add", style = Ink.type.control, color = Ink.colors.textAccent)
                                },
                                onClick = {
                                    act { ledger ->
                                        val ready = if (view.draft) Actions.planDraft(ledger, view.trip) else ledger
                                        Actions.file(ready, booking.reservationId, tripId)
                                    }
                                },
                            )
                        }
                    }
                }
            }

            if (!view.draft) item { Eyebrow("Bookings", view.members.count { it.standing == null }) }
            if (!view.draft) item {
                PaperCard(tentative = view.suggested) {
                    if (view.members.isEmpty()) {
                        Text("Nothing booked yet.", style = Ink.type.bodySmall, color = Ink.colors.muted)
                    }
                    // What still counts reads first; a cancelled or replaced booking stays findable below it.
                    view.members.sortedWith(
                        compareBy<Reservation> { it.standing != null }.thenBy(nullsLast()) { it.effective().dateSpan?.start },
                    ).forEach { booking ->
                        BookingRow(booking, outside = booking.outsideTrip(view.start, view.end)) {
                            onBooking(booking.reservationId)
                        }
                    }
                }
            }

            if (view.background.isNotEmpty()) {
                item { Eyebrow("Dining and events", view.background.size, expanded = alsoOpen) { alsoOpen = !alsoOpen } }
                if (alsoOpen) {
                    item {
                        PaperCard {
                            view.background.sortedBy { it.effective().dateSpan?.start }.forEach { booking ->
                                BookingRow(booking, outside = booking.outsideTrip(view.start, view.end)) {
                                    onBooking(booking.reservationId)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    when (val open = sheet) {
        null -> Unit
        is TripSheet.Item -> {
            val item = view.checklist.items.firstOrNull { it.id == open.item }
            if (item == null) sheet = null
            else ItemSheet(
                view, item, act,
                onBooking = { sheet = null; onBooking(it) },
                onAdd = { sheet = TripSheet.AddBooking(it) },
            ) { sheet = null }
        }
        TripSheet.Plan -> TripFormSheet(view.trip, act, draft = true, shownTitle = view.title) { sheet = null }
        TripSheet.Edit -> TripFormSheet(view.trip, act, shownTitle = view.title) { sheet = null }
        TripSheet.Rename -> RenameSheet(tripId, view.title, act) { sheet = null }
        TripSheet.AddItem -> AddItemSheet(tripId, act) { sheet = null }
        is TripSheet.AddBooking -> BookingFormSheet(
            trips = listOf(view),
            tripId = tripId,
            prefill = null,
            act = act,
            startAs = open.startAs,
        ) { sheet = null }
        TripSheet.Menu -> TripMenuSheet(
            onRename = { sheet = TripSheet.Rename },
            onEdit = { sheet = TripSheet.Edit },
            onAddBooking = { sheet = TripSheet.AddBooking(ReservationType.FLIGHT) },
            onDelete = {
                sheet = null
                onBack()
                act { Actions.deleteTrip(it, tripId) }
            },
        ) { sheet = null }
        TripSheet.SuggestionMenu -> SuggestionMenuSheet(
            onRename = { sheet = TripSheet.KeepNamed },
            onNotATrip = {
                val ids = view.members.map { it.reservationId }
                sheet = null
                onBack()
                act { Actions.dismissSuggestion(it, ids) }
            },
        ) { sheet = null }
        TripSheet.KeepNamed -> KeepNamedSheet(
            suggestedName = view.title,
            onSave = { chosen ->
                // The shown title is recomputed; passing it would store and freeze the app-given name.
                val name = chosen.takeUnless { it == view.title }
                act { Actions.acceptSuggestion(it, view.suggestion(), name) }
            },
        ) { sheet = null }
    }
}

@Composable
private fun TripMenuSheet(
    onRename: () -> Unit,
    onEdit: () -> Unit,
    onAddBooking: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirming by remember { mutableStateOf(false) }
    Sheet(null, onDismiss) {
        ListRow("Rename", trailing = { Chevron() }, onClick = onRename)
        ListRow("Edit trip", trailing = { Chevron() }, onClick = onEdit)
        ListRow("Add booking", trailing = { Chevron() }, onClick = onAddBooking)
        if (confirming) {
            Text(
                "Its bookings go back to be sorted. Marks and your own items are lost.",
                style = Ink.type.bodySmall,
                color = Ink.colors.body,
            )
            AppButton("Delete this trip", Modifier.fillMaxWidth(), ButtonKind.DANGER, onClick = onDelete)
        } else {
            ListRow("Delete trip", titleColor = Ink.colors.textDanger, onClick = { confirming = true })
        }
    }
}

@Composable
private fun SuggestionMenuSheet(onRename: () -> Unit, onNotATrip: () -> Unit, onDismiss: () -> Unit) {
    Sheet(null, onDismiss) {
        ListRow("Keep with another name…", trailing = { Chevron() }, onClick = onRename)
        ListRow("Not a trip", onClick = onNotATrip)
    }
}

@Composable
private fun RenameSheet(tripId: String, title: String, act: Act, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(title) }
    Sheet("Rename", onDismiss) {
        Field("Name", name, { name = it })
        AppButton("Save", Modifier.fillMaxWidth(), ButtonKind.PRIMARY, enabled = name.isNotBlank()) {
            act { Actions.renameTrip(it, tripId, name, title) }
            onDismiss()
        }
    }
}

@Composable
private fun KeepNamedSheet(suggestedName: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(suggestedName) }
    Sheet("Keep with another name", onDismiss) {
        Field("Name", name, { name = it })
        AppButton("Save", Modifier.fillMaxWidth(), ButtonKind.PRIMARY, enabled = name.isNotBlank()) {
            onSave(name.trim())
            onDismiss()
        }
    }
}

@Composable
private fun AddItemSheet(tripId: String, act: Act, onDismiss: () -> Unit) {
    var label by remember { mutableStateOf("") }
    Sheet("Add item", onDismiss) {
        Field("What needs doing", label, { label = it }, placeholder = "Book the ferry")
        AppButton("Add", Modifier.fillMaxWidth(), ButtonKind.PRIMARY, enabled = label.isNotBlank()) {
            act { Actions.addCustomItem(it, tripId, label.trim()) }
            onDismiss()
        }
    }
}
