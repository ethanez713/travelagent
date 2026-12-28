package com.ezhou.travelagent.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.ezhou.travelagent.R
import ledger.Actions
import ledger.Dashboard
import ledger.Ledger
import ledger.Reservation
import ledger.Trip
import ledger.TripView
import ledger.UnreadMail
import ledger.cellText
import ledger.isOpen
import ledger.name
import ledger.spanText
import ledger.title
import ledger.whenText

/** Shows [sheet], or closes it when what it is about has gone. */
@Composable
fun OpenSheet(sheet: AppSheet, dashboard: Dashboard, ledger: Ledger, phone: Phone, act: Act, nav: Nav) {
    @Composable
    fun onTrip(key: String, content: @Composable (TripView) -> Unit) {
        val view = dashboard.trip(key)
        if (view == null) Close(nav.close) else content(view)
    }
    when (sheet) {
        AppSheet.NewTrip -> TripFormSheet(null, null, act, onDismiss = nav.close)
        AppSheet.AddHome -> AddHomeSheet(ledger.settings.homePlaces, act, nav.close)
        is AppSheet.TripMenu -> onTrip(sheet.trip) { TripMenuSheet(it, act, nav) }
        is AppSheet.Checklist -> onTrip(sheet.trip) { ChecklistSheet(it, nav) }
        is AppSheet.Rename -> onTrip(sheet.trip) { view ->
            NameSheet("Rename", view.title, nav.close) { name -> act { Actions.renameTrip(it, view.trip.id, name, view.title) } }
        }
        is AppSheet.KeepNamed -> onTrip(sheet.trip) { view ->
            NameSheet("Keep with another name", view.title, nav.close) { name ->
                // The shown title is recomputed; passing it would store and freeze the app-given name.
                act.keep(view, name.takeUnless { it == view.title }, nav)
            }
        }
        is AppSheet.EditTrip -> onTrip(sheet.trip) { TripFormSheet(it.trip, it.title, act, booked = it, onDismiss = nav.close) }
        is AppSheet.Plan -> onTrip(sheet.trip) { view ->
            if (view.draft) TripFormSheet(view.trip, view.title, act, draft = true, onDismiss = nav.close) else Close(nav.close)
        }
        is AppSheet.AddItem -> onTrip(sheet.trip) { AddItemSheet(it.trip.id, act, nav.close) }
        is AppSheet.Pending -> onTrip(sheet.trip) { view ->
            if (view.pending.isEmpty()) Close(nav.close) else PendingSheet(view, act, nav)
        }
        is AppSheet.Item -> onTrip(sheet.trip) { view ->
            val item = view.checklist.items.firstOrNull { it.id == sheet.item }
            if (item == null) Close(nav.close) else ItemSheet(view, item, dashboard, phone, act, nav)
        }
        is AppSheet.AddBooking -> {
            val mail = sheet.mail?.let { key -> dashboard.unread.firstOrNull { it.messageKey == key } }
            if (sheet.mail != null && mail == null) Close(nav.close)
            // A booking for a trip already over needs no choosing: the past files itself.
            else AddBookingSheet(
                sheet, ledger, dashboard.tripsToFileOn.filter { it in dashboard.upcoming || it.key == sheet.trip }, mail, phone, act, nav.close,
            )
        }
        is AppSheet.ChooseTrip -> {
            val booking = ledger.reservations.firstOrNull { it.reservationId == sheet.booking }
            if (booking == null) Close(nav.close) else ChooseTripSheet(booking, dashboard.tripsToFileOn, act, nav)
        }
        is AppSheet.Mail -> {
            val mail = dashboard.unread.firstOrNull { it.messageKey == sheet.key }
            if (mail == null) Close(nav.close) else MailSheet(mail, phone, act, nav)
        }
    }
}

@Composable
private fun TripMenuSheet(view: TripView, act: Act, nav: Nav) {
    var confirming by remember { mutableStateOf(false) }
    if (confirming) {
        Sheet(
            "Delete ${view.title}?",
            nav.close,
            footer = {
                AppButton("Delete trip", Modifier.fillMaxWidth(), ButtonKind.DANGER, height = 40.dp) {
                    nav.close()
                    nav.back()
                    act.deleteTrip(view)
                }
            },
        ) {
            Line("Its bookings go back to Mail. Its marks and to-dos are deleted.", Type.body, maxLines = 4)
        }
        return
    }
    Sheet(view.title, nav.close, subtitle = view.spanText(Today), padded = false) {
        val standing = view.checklist.items.filter { it.item != null }
        if (standing.isNotEmpty()) {
            ListRow(
                "Checklist", meta = "${standing.count { !it.isOpen }} of ${standing.size} settled", icon = R.drawable.ic_circle_check,
                onClick = { nav.open(AppSheet.Checklist(view.key)) },
            ) { Chevron() }
        }
        ListRow("Rename", icon = R.drawable.ic_pencil, onClick = { nav.open(AppSheet.Rename(view.key)) }) { Chevron() }
        ListRow("Edit trip", meta = "name, dates, destination", icon = R.drawable.ic_calendar_days, onClick = {
            nav.open(AppSheet.EditTrip(view.key))
        }) { Chevron() }
        ListRow("Add booking", icon = R.drawable.ic_plus, onClick = { nav.open(AppSheet.AddBooking(view.key)) }) { Chevron() }
        ListRow("Delete trip", icon = R.drawable.ic_x, iconTint = Colors.gap, titleColor = Colors.gap, onClick = { confirming = true })
    }
}

/** All five standing questions of a trip, those the ribbon has no tile for included. */
@Composable
private fun ChecklistSheet(view: TripView, nav: Nav) {
    Sheet("Checklist", nav.close, subtitle = view.title, padded = false) {
        view.checklist.items.filter { it.item != null }.forEach { result ->
            ListRow(
                result.title,
                Modifier.semantics(mergeDescendants = true) {},
                icon = itemIcon(result), iconTint = stateColor(result.state),
                onClick = { nav.open(AppSheet.Item(view.key, result.id)) },
            ) {
                Line(view.cellText(result), Type.metaStrong, if (result.isOpen) stateColor(result.state) else Colors.muted)
                Chevron()
            }
        }
    }
}

/** Creates a trip, edits a stored one, or plans a [draft]. [booked] shows when its bookings put it, with no dates given. */
@Composable
private fun TripFormSheet(
    existing: Trip?,
    shownTitle: String?,
    act: Act,
    draft: Boolean = false,
    booked: TripView? = null,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(shownTitle.orEmpty()) }
    var from by remember { mutableStateOf(existing?.plannedStart) }
    var to by remember { mutableStateOf(existing?.plannedEnd) }
    var destination by remember { mutableStateOf(existing?.destination.orEmpty()) }
    var picking by remember { mutableStateOf(false) }
    fun save(asDraft: Boolean) {
        val where = destination.trim().ifEmpty { null }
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
            draft -> "Plan ${shownTitle.orEmpty()}"
            existing == null -> "New trip"
            else -> "Edit trip"
        },
        onDismiss,
        footer = {
            if (existing == null || draft) {
                AppButton("Save as draft", Modifier.fillMaxWidth(), enabled = name.isNotBlank(), height = 40.dp) { save(asDraft = true) }
            }
            SheetButtons("Save", name.isNotBlank(), onDismiss) { save(asDraft = false) }
        },
    ) {
        Field("Name", name, { name = it }, placeholder = "Lakes in October", capitals = KeyboardCapitalization.Words)
        PickField(
            "Dates", rangeText(from, to, Today), placeholder = if (booked?.start == null) "Choose dates" else "${booked.spanText(Today)}, by its bookings",
            onClear = { from = null; to = null },
        ) { picking = true }
        Field("Destination", destination, { destination = it }, placeholder = "optional", capitals = KeyboardCapitalization.Words)
    }
    if (picking) {
        DateRangeSheet(from, to, onDismiss = { picking = false }, near = booked?.start) { start, end ->
            from = start
            to = end
        }
    }
}

@Composable
private fun NameSheet(title: String, current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    Sheet(title, onDismiss, footer = {
        SheetButtons("Save", name.isNotBlank(), onDismiss) {
            onSave(name.trim())
            onDismiss()
        }
    }) { Field("Name", name, { name = it }, capitals = KeyboardCapitalization.Words, focused = true) }
}

@Composable
private fun AddItemSheet(tripId: String, act: Act, onDismiss: () -> Unit) {
    var label by remember { mutableStateOf("") }
    Sheet("Add to-do", onDismiss, footer = {
        SheetButtons("Add", label.isNotBlank(), onDismiss) {
            act { Actions.addCustomItem(it, tripId, label.trim()) }
            onDismiss()
        }
    }) { Field("What needs doing", label, { label = it }, placeholder = "Book the ferry", focused = true) }
}

/** Adds to the places getting there and back are judged against. */
@Composable
private fun AddHomeSheet(places: List<String>, act: Act, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val added = splitPlaces(text)
    Sheet("Add home", onDismiss, subtitle = "decides getting there and back", footer = {
        SheetButtons("Add", added.isNotEmpty(), onDismiss) {
            act { Actions.setHome(it, (places + added).distinct()) }
            onDismiss()
        }
    }) {
        Field("Airport codes or cities", text, { text = it }, placeholder = "ORD, MDW, Chicago", capitals = KeyboardCapitalization.Words, focused = true)
    }
}

/** The bookings waiting to join a trip. */
@Composable
private fun PendingSheet(view: TripView, act: Act, nav: Nav) {
    val cities = PlaceNames
    Sheet(
        "Add to ${view.title}",
        nav.close,
        padded = false,
        footer = if (view.pending.size < 2) null else ({
            AppButton("Add all ${view.pending.size}", Modifier.fillMaxWidth(), ButtonKind.PRIMARY, height = 40.dp) {
                act.addTo(view.trip, view.title, view.pending.map { it.reservationId })
                nav.close()
            }
        }),
    ) {
        view.pending.forEach { booking ->
            ListRow(
                booking.name(cities),
                meta = booking.whenText(Today),
                icon = typeIcon(booking.effective().type),
                minHeight = 48.dp,
                onClick = { nav.close(); nav.booking(booking.reservationId) },
            ) {
                AppButton("Add", kind = ButtonKind.PRIMARY) { act.addTo(view.trip, view.title, listOf(booking.reservationId)) }
            }
        }
    }
}

@Composable
private fun ChooseTripSheet(booking: Reservation, trips: List<TripView>, act: Act, nav: Nav) {
    val id = booking.reservationId
    val name = booking.name(PlaceNames)
    val current = trips.firstOrNull { it.trip.id == booking.tripId }
    var naming by remember { mutableStateOf(false) }
    if (naming) {
        NameSheet("New trip for $name", "", nav.close) { chosen -> act { Actions.fileAsNewTrip(it, listOf(id), chosen) } }
        return
    }
    Sheet(if (current == null) "Add to a trip" else "Move to another trip", nav.close, subtitle = "$name, ${booking.whenText(Today)}", padded = false) {
        trips.filter { it != current }.forEach { view ->
            ListRow(view.title, meta = view.spanText(Today), onClick = {
                act.moveTo(view, id)
                nav.close()
            })
        }
        AddRow("New trip") { naming = true }
    }
}

@Composable
private fun MailSheet(mail: UnreadMail, phone: Phone, act: Act, nav: Nav) {
    val from = listOfNotNull(mail.senderDomain, mail.receivedAt.receivedText(Today)).joinToString(", ")
    Sheet(mail.subject, nav.close, subtitle = from, footer = {
        AppButton("Enter details", Modifier.fillMaxWidth(), ButtonKind.PRIMARY, height = 40.dp) {
            nav.open(AppSheet.AddBooking(mail = mail.messageKey))
        }
    }) {
        AppButton("Open mail", Modifier.fillMaxWidth()) { phone.openLink(mail.link) }
        AppButton("Dismiss", Modifier.fillMaxWidth()) {
            act.dismissMail(mail.messageKey)
            nav.close()
        }
    }
}

fun splitPlaces(text: String): List<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
