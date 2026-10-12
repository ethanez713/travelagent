package com.ezhou.travelagent.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.Locale
import ledger.Actions
import ledger.BookingStatus
import ledger.DateText
import ledger.EditableField
import ledger.Filing
import ledger.ParseConfidence
import ledger.ParsedReservation
import ledger.Reservation
import ledger.ReservationType
import ledger.TripView
import ledger.UnreadMail
import ledger.displayName
import ledger.headline
import ledger.standing
import ledger.usDateLine
import ledger.usText
import ledger.usTextWithZone
import ledger.usWhen

fun openLink(context: Context, link: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
    } catch (_: ActivityNotFoundException) {
        // No browser or Gmail to hand the link to; there is nothing else to open it with.
    }
}

@Composable
fun BookingScreen(
    reservation: Reservation,
    /** The booking that took this one's place, when it was replaced. */
    replacement: Reservation?,
    trips: List<TripView>,
    act: Act,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var editing by remember { mutableStateOf<EditableField?>(null) }
    var moving by remember { mutableStateOf(false) }
    val shown = reservation.effective()
    val trip = trips.firstOrNull { it.trip.id == reservation.tripId && reservation.filing == Filing.FILED }
    // Dining and events sit on whichever trip's dates hold them; there is no filing to change.
    val sortable = reservation.filing == Filing.FILED || reservation.filing == Filing.INBOX

    Column(Modifier.fillMaxSize()) {
        TopBar(reservation.headline(), onBack)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(Space.sibling),
        ) {
            item {
                val facts = listOfNotNull(
                    shown.usWhen(),
                    sourceLine(reservation),
                    replacement?.let { "replaced by ${it.headline()}" } ?: reservation.standing,
                )
                Value(facts.joinToString(" · "), Ink.colors.body)
            }
            item {
                PaperCard {
                    EditableField.entries.forEach { field ->
                        ListRow(
                            title = field.label,
                            titleColor = Ink.colors.muted,
                            trailing = {
                                if (field in reservation.edits) Tag("edited")
                                Value(shown.valueOf(field).ifBlank { "—" }, Ink.colors.heading, Modifier.widthIn(max = 210.dp))
                            },
                            onClick = { editing = field },
                        )
                    }
                }
            }
            if (sortable) {
                item {
                    PaperCard {
                        ListRow(
                            title = "Trip",
                            titleColor = Ink.colors.muted,
                            trailing = {
                                Value(trip?.trip?.displayName ?: "not on a trip", Ink.colors.heading, Modifier.widthIn(max = 210.dp))
                                Chevron()
                            },
                            onClick = { moving = true },
                        )
                    }
                }
            }
            reservation.origin?.let { origin ->
                item { AppButton("Open email", Modifier.fillMaxWidth()) { openLink(context, origin.link) } }
            }
        }
    }

    editing?.let { field ->
        FieldSheet(reservation, field, act) { editing = null }
    }
    if (moving) {
        val id = reservation.reservationId
        Sheet(if (trip == null) "Add to a trip" else "Move to another trip", onDismiss = { moving = false }) {
            trips.filter { it.trip.id != trip?.trip?.id }.forEach { view ->
                ListRow(view.trip.displayName, trailing = { Value(view.usDateLine()) }) {
                    act { Actions.file(it, id, view.trip.id) }
                    moving = false
                }
            }
            if (trip != null) {
                AppButton("Take off ${trip.trip.displayName}", Modifier.fillMaxWidth()) {
                    act { Actions.unfile(it, id) }
                    moving = false
                }
            }
            AppButton("Not mine", Modifier.fillMaxWidth(), ButtonKind.DANGER) {
                moving = false
                onBack()
                act { Actions.notMine(it, id) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FieldSheet(reservation: Reservation, field: EditableField, act: Act, onDismiss: () -> Unit) {
    val id = reservation.reservationId
    val options = when (field) {
        EditableField.TYPE -> ReservationType.entries.map { it.name }
        EditableField.STATUS -> BookingStatus.entries.map { it.name }
        else -> null
    }
    var text by remember { mutableStateOf(reservation.effective().editText(field)) }
    var picking by remember { mutableStateOf(false) }
    val timed = field == EditableField.START || field == EditableField.END
    val read = if (timed) parseTime(text) else null
    val valid = !timed || read != null
    Sheet(field.label, onDismiss) {
        if (options != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sibling)) {
                options.forEach { option ->
                    AppButton(
                        option.lowercase(Locale.ROOT),
                        kind = if (option.equals(text, ignoreCase = true)) ButtonKind.PRIMARY else ButtonKind.SECONDARY,
                    ) {
                        act { Actions.edit(it, id, field, option) }
                        onDismiss()
                    }
                }
            }
        } else {
            Field(
                field.label,
                text,
                { text = it },
                mono = timed || field == EditableField.CONFIRMATION,
                placeholder = if (timed) TIME_HINT else "",
                error = if (valid) null else TIME_ERROR,
                reading = read?.spoken(),
                trailing = if (timed) {
                    { DateButton { picking = true } }
                } else null,
            )
            AppButton("Save", Modifier.fillMaxWidth(), ButtonKind.PRIMARY, enabled = valid) {
                val value = read?.render() ?: text.trim()
                act { Actions.edit(it, id, field, value) }
                onDismiss()
            }
        }
        if (field in reservation.edits) {
            AppButton(
                if (reservation.origin != null) "Reset to the email's value" else "Reset",
                Modifier.fillMaxWidth(),
            ) {
                act { Actions.edit(it, id, field, null) }
                onDismiss()
            }
        }
    }
    if (picking) {
        DateSheet(typedDate(text), onDismiss = { picking = false }) { day ->
            text = DateText.keepingTime(text, day)
        }
    }
}

/** A booking entered by hand: on [tripId] when set, and settling [prefill] when it came from unread mail. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BookingFormSheet(
    trips: List<TripView>,
    tripId: String?,
    prefill: UnreadMail?,
    act: Act,
    startAs: ReservationType = ReservationType.FLIGHT,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var type by remember { mutableStateOf(startAs) }
    var title by remember { mutableStateOf(prefill?.subject.orEmpty()) }
    var start by remember { mutableStateOf("") }
    var end by remember { mutableStateOf("") }
    var from by remember { mutableStateOf("") }
    var to by remember { mutableStateOf("") }
    var trip by remember { mutableStateOf(tripId) }
    var picking by remember { mutableStateOf<BookingDate?>(null) }
    val begins = parseTime(start)
    val finishes = parseTime(end)
    val startOk = begins != null
    val endOk = end.isBlank() || finishes != null
    val ordered = begins == null || finishes == null || finishes.value >= begins.value
    val stay = type == ReservationType.LODGING
    val car = type == ReservationType.CAR

    Sheet("Add booking", onDismiss) {
        prefill?.let { mail ->
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.sibling),
            ) {
                Value(mail.receivedAt.receivedLabel(), modifier = Modifier.weight(1f))
                AppButton("Open email") { openLink(context, mail.link) }
                AppButton("Not a booking") {
                    act { Actions.dismissUnread(it, mail.messageKey) }
                    onDismiss()
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sibling)) {
            ENTERABLE.forEach { option ->
                AppButton(
                    option.wire,
                    kind = if (option == type) ButtonKind.PRIMARY else ButtonKind.SECONDARY,
                ) { type = option }
            }
        }
        Field("Title", title, { title = it }, placeholder = if (stay) "Hotel Portland" else if (car) "Avis" else "WN 8169")
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sibling)) {
            Field(
                if (stay) "Check-in" else if (car) "Pick-up" else "Departs", start, { start = it },
                Modifier.weight(1f), mono = true,
                placeholder = if (stay) DATE_HINT else TIME_HINT,
                error = if (start.isBlank() || startOk) null else if (stay) DATE_ERROR else TIME_ERROR,
                reading = begins?.spoken(),
                trailing = { DateButton { picking = BookingDate.START } },
            )
            Field(
                if (stay) "Check-out" else if (car) "Drop-off" else "Arrives", end, { end = it },
                Modifier.weight(1f), mono = true,
                placeholder = if (stay) DATE_HINT else TIME_HINT,
                error = if (!endOk) (if (stay) DATE_ERROR else TIME_ERROR) else if (!ordered) "Ends before it starts" else null,
                reading = finishes?.spoken(),
                trailing = { DateButton { picking = BookingDate.END } },
            )
        }
        if (!stay) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sibling)) {
                Field(if (car) "Pick-up at" else "From", from, { from = it }, Modifier.weight(1f), placeholder = "ORD")
                Field(if (car) "Drop-off at" else "To", to, { to = it }, Modifier.weight(1f), placeholder = if (car) "ORD" else "PDX")
            }
        }
        if (tripId == null && trips.isNotEmpty()) {
            Eyebrow("Trip")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sibling)) {
                AppButton("Sort later", kind = if (trip == null) ButtonKind.PRIMARY else ButtonKind.SECONDARY) { trip = null }
                trips.forEach { view ->
                    AppButton(
                        "${view.trip.displayName} · ${view.usDateLine()}",
                        kind = if (trip == view.trip.id) ButtonKind.PRIMARY else ButtonKind.SECONDARY,
                    ) { trip = view.trip.id }
                }
            }
        }
        AppButton("Save", Modifier.fillMaxWidth(), ButtonKind.PRIMARY, enabled = title.isNotBlank() && startOk && endOk && ordered) {
            val parsed = ParsedReservation(
                type = type,
                bookingStatus = BookingStatus.CONFIRMED,
                title = title.trim(),
                start = begins,
                end = finishes,
                fromName = from.trim().takeIf { it.isNotEmpty() && !stay },
                toName = to.trim().takeIf { it.isNotEmpty() && !stay },
                parseConfidence = ParseConfidence.MANUAL,
            )
            act { Actions.addManual(it, parsed, trip, prefill?.messageKey) }
            onDismiss()
        }
    }
    picking?.let { target ->
        val current = if (target == BookingDate.START) start else end
        DateSheet(typedDate(current), onDismiss = { picking = null }) { day ->
            val written = DateText.keepingTime(current, day)
            if (target == BookingDate.START) start = written else end = written
        }
    }
}

private enum class BookingDate { START, END }

private fun sourceLine(reservation: Reservation): String = when {
    reservation.origin == null -> "entered by hand"
    reservation.parsed.parseConfidence == ParseConfidence.REVIEW -> "read from email, check it"
    else -> "read from email"
}

private val EditableField.label: String
    get() = when (this) {
        EditableField.TITLE -> "Title"
        EditableField.TYPE -> "Type"
        EditableField.STATUS -> "Status"
        EditableField.START -> "Starts"
        EditableField.END -> "Ends"
        EditableField.FROM -> "From"
        EditableField.TO -> "To"
        EditableField.CONFIRMATION -> "Confirmation"
        EditableField.PROVIDER -> "Provider"
    }

private fun Reservation.valueOf(field: EditableField): String = when (field) {
    EditableField.TITLE -> parsed.title
    EditableField.TYPE -> parsed.type.wire
    EditableField.STATUS -> parsed.bookingStatus.wire
    EditableField.START -> parsed.start?.usTextWithZone().orEmpty()
    EditableField.END -> parsed.end?.usTextWithZone().orEmpty()
    EditableField.FROM -> parsed.fromName.orEmpty()
    EditableField.TO -> parsed.toName.orEmpty()
    EditableField.CONFIRMATION -> parsed.confirmation.orEmpty()
    EditableField.PROVIDER -> parsed.provider.orEmpty()
}

private val ENTERABLE = listOf(
    ReservationType.FLIGHT, ReservationType.RAIL, ReservationType.BUS,
    ReservationType.FERRY, ReservationType.LODGING, ReservationType.CAR,
)
private fun Reservation.editText(field: EditableField): String = when (field) {
    EditableField.START -> parsed.start?.usText().orEmpty()
    EditableField.END -> parsed.end?.usText().orEmpty()
    else -> valueOf(field)
}

private const val TIME_HINT = "11/21/26 8:00am"
