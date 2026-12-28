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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.ezhou.travelagent.R
import java.time.LocalDate
import ledger.Actions
import ledger.BookingStatus
import ledger.ChecklistItem
import ledger.Dashboard
import ledger.EditableField
import ledger.Filing
import ledger.Ledger
import ledger.Reservation
import ledger.RibbonPiece
import ledger.TripView
import ledger.itemOf
import ledger.name
import ledger.text
import ledger.nightCount
import ledger.spanText

/** What the app read, then the mail it read it from. Nothing here is typed: a wrong reading is corrected from the menu. */
@Composable
fun BookingScreen(reservation: Reservation, ledger: Ledger, dashboard: Dashboard, phone: Phone, act: Act, nav: Nav) {
    val cities = PlaceNames
    val id = reservation.reservationId
    val name = reservation.name(cities)
    val trips = dashboard.upcoming + dashboard.past
    val trip = trips.firstOrNull { it.trip.id == reservation.tripId && reservation.filing == Filing.FILED }
    val replacement = reservation.supersededBy?.let { by -> ledger.reservations.firstOrNull { it.reservationId == by } }
    val origin = reservation.origin
    var correcting by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopBar(reservation.text(cities).title, nav.back) {
            Status(reservation)
            BookingMenu(reservation, trip, act, nav, name, onCorrect = { correcting = true }, onMail = { phone.openLink(it) })
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (trip != null) SurroundingRibbon(trip, reservation, Today)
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
            FactBlock(reservation) { correcting = true }
            if (reservation.filing.isSortable) TripRow(reservation, trip, nav)
            if (origin != null) MailSection(origin, phone)
        }
    }
    if (correcting) CorrectSheet(reservation, act) { correcting = false }
}

@Composable
private fun Status(reservation: Reservation) {
    val status = reservation.effective().bookingStatus
    val replaced = reservation.supersededBy != null
    Line(
        if (replaced) "Replaced" else status.label,
        Type.metaStrong,
        when {
            replaced -> Colors.muted
            status == BookingStatus.CONFIRMED -> Colors.ok
            status == BookingStatus.CANCELLED -> Colors.gap
            else -> Colors.soon
        },
    )
}

@Composable
private fun BookingMenu(
    reservation: Reservation,
    trip: TripView?,
    act: Act,
    nav: Nav,
    name: String,
    onCorrect: () -> Unit,
    onMail: (String) -> Unit,
) {
    val id = reservation.reservationId
    val origin = reservation.origin
    var open by remember { mutableStateOf(false) }
    fun choose(action: () -> Unit): () -> Unit = {
        open = false
        action()
    }
    Box {
        IconAction(R.drawable.ic_ellipsis_vertical, "Booking actions") { open = true }
        DropdownMenu(
            open, { open = false }, Modifier.widthIn(min = 236.dp),
            shape = RoundedCornerShape(Radius.card), containerColor = Colors.control,
        ) {
            if (origin != null) MenuRow(R.drawable.ic_pencil, "Correct a detail", "when the mail was read wrong", onClick = choose(onCorrect))
            else MenuRow(R.drawable.ic_pencil, "Edit a detail", onClick = choose(onCorrect))
            if (reservation.filing.isSortable) {
                MenuRow(R.drawable.ic_repeat, if (trip == null) "Add to a trip" else "Move to another trip", onClick = choose { nav.open(AppSheet.ChooseTrip(id)) })
            }
            if (reservation.filing.isSortable && trip != null) {
                MenuRow(R.drawable.ic_circle_minus, "Take off this trip", onClick = choose { act.takeOff(trip.title, id) })
            }
            if (origin != null) MenuRow(R.drawable.ic_external_link, "Open in Gmail", onClick = choose { onMail(origin.link) })
            if (reservation.filing.isSortable) {
                MenuRow(R.drawable.ic_x, "Not mine", tint = Colors.gap, onClick = choose {
                    nav.back()
                    act.notMine(name, id)
                })
            }
        }
    }
}

@Composable
private fun MenuRow(icon: Int, text: String, meta: String? = null, tint: Color = Colors.text, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Column {
                Line(text, Type.row, tint)
                if (meta != null) Meta(meta)
            }
        },
        leadingIcon = { Glyph(icon, if (tint == Colors.text) Colors.muted else tint, 17.dp) },
        onClick = onClick,
    )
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
private fun TripRow(reservation: Reservation, trip: TripView?, nav: Nav) {
    ListRow(
        trip?.title ?: "Not on a trip",
        icon = R.drawable.ic_luggage,
        iconTint = Colors.muted,
        minHeight = 40.dp,
        onClick = trip?.let { { nav.trip(it.key) } },
    ) {
        if (trip == null) AppButton("Add to a trip", kind = ButtonKind.PRIMARY) { nav.open(AppSheet.ChooseTrip(reservation.reservationId)) }
        else {
            Meta(trip.partPlayedBy(reservation))
            Chevron()
        }
    }
}

/** `3 of 8 nights`, `way there`: what the trip has this booking for. */
@Composable
private fun TripView.partPlayedBy(booking: Reservation): String {
    val id = booking.reservationId
    val held = ribbon.filterIsInstance<RibbonPiece.Nights>().filter { it.stay?.reservationId == id }.sumOf { it.nights.size }
    val ride = ribbon.filterIsInstance<RibbonPiece.Ride>().firstOrNull { piece -> piece.legs.any { it.reservationId == id } }
    return when {
        held > 0 -> "$held of ${nights(nightCount)}"
        ride != null -> when (itemOf(ride)?.item) {
            ChecklistItem.GETTING_THERE -> "way there"
            ChecklistItem.GETTING_BACK -> "way back"
            else -> spanText(Today)
        }
        else -> spanText(Today)
    }
}

/** Every field the app keeps of a booking, what the mail said where you changed it, and a way back to that. */
@Composable
private fun CorrectSheet(reservation: Reservation, act: Act, onDismiss: () -> Unit) {
    val today = Today
    val shown = reservation.effective()
    val type = shown.type
    var editing by remember { mutableStateOf<EditableField?>(null) }
    editing?.let { field ->
        return FieldSheet(
            reservation, field,
            onSave = { value -> act { Actions.edit(it, reservation.reservationId, field, value) } },
            onDismiss = { editing = null },
        )
    }
    val byHand = reservation.origin == null
    Sheet(
        if (byHand) "Edit a detail" else "Correct a detail",
        onDismiss,
        subtitle = reservation.name(PlaceNames),
        padded = false,
        footer = if (reservation.edits.isEmpty()) null else ({
            AppButton("Reset all edits", Modifier.fillMaxWidth(), height = 40.dp) {
                act.resetEdits(reservation.reservationId)
                onDismiss()
            }
        }),
    ) {
        EditableField.entries.filter { it.isShownFor(shown) }.forEach { field ->
            val label = field.label(type)
            val edited = field in reservation.edits
            Row(
                Modifier.fillMaxWidth().ruleAbove().clickable(onClickLabel = "Edit") { editing = field }
                    .heightIn(min = 44.dp).padding(start = Space.side, end = if (edited) 6.dp else Space.side, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Line(label, Type.meta, Colors.muted, Modifier.width(withText(96.dp)), maxLines = 2)
                Column(Modifier.weight(1f)) {
                    val value = shown.valueOf(field, today)
                    Line(value.ifBlank { "none" }, Type.value, if (value.isBlank()) Colors.muted else Colors.text, maxLines = 3)
                    if (edited) {
                        val before = reservation.valueOf(field, today).ifBlank { "nothing" }
                        Meta(if (byHand) "was $before" else "mail says $before", maxLines = 2)
                    }
                }
                if (edited) {
                    Tag("edited", Colors.link)
                    TextAction("Reset", "Reset $label") { act.edit("$label reset", reservation.reservationId, field, null) }
                } else Chevron()
            }
        }
    }
}

private const val NEIGHBOURS = 2
