package com.ezhou.travelagent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.ezhou.travelagent.R
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import ledger.ChecklistItem
import ledger.Dashboard
import ledger.EditableField
import ledger.Extension
import ledger.Fixes
import ledger.ItemResult
import ledger.Mark
import ledger.Reservation
import ledger.ReservationType
import ledger.RibbonPiece
import ledger.TripView
import ledger.WallTime
import ledger.because
import ledger.brief
import ledger.coversFor
import ledger.dayText
import ledger.isOpen
import ledger.name
import ledger.nightCount
import ledger.settledLine
import ledger.spanText
import ledger.title
import ledger.weekday
import ledger.whenText

/** What one checklist item needs, and every way to settle it. */
@Composable
fun ItemSheet(view: TripView, result: ItemResult, dashboard: Dashboard, phone: Phone, act: Act, nav: Nav) {
    val item = result.item ?: return Close(nav.close)
    val today = Today
    val cities = PlaceNames
    val tripId = view.trip.id
    val previous = view.trip.marks[item]
    val fixable = result.isOpen && !view.suggested
    val fixes = remember(view, result, dashboard) { Fixes.of(result, view, dashboard, cities) }
    var note by remember { mutableStateOf("") }
    val noteFocus = remember { FocusRequester() }

    fun settle(kind: Mark.Kind, text: String? = null) {
        act.mark(tripId, item, Mark(kind, text?.trim()?.ifEmpty { null }, coversFor(item, result, previous)))
        nav.close()
    }

    Sheet(
        title = result.heading(today),
        subtitle = result.subheading(view),
        onDismiss = nav.close,
        padded = false,
        footer = if (!fixable) null else ({
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Field(
                    null, note, { note = it }, Modifier.weight(1f).focusRequester(noteFocus),
                    placeholder = if (item == ChecklistItem.BEDS) "Staying with family" else "Getting a ride",
                    spoken = "Note on how it is handled",
                )
                AppButton("Save note", kind = ButtonKind.PRIMARY, height = 40.dp, enabled = note.isNotBlank()) {
                    settle(Mark.Kind.HANDLED, note)
                }
            }
        }),
    ) {
        Box(Modifier.padding(start = Space.side, end = Space.side, bottom = 4.dp)) { ItemRibbon(view, result) }
        if (result.evidence.isNotEmpty()) {
            Section(if (result.isOpen) "Booked" else "Settled by")
            result.evidence.forEach { booking -> EvidenceRow(booking, nav) }
        }
        val partial = previous?.takeIf { it.covers.isNotEmpty() || !result.isOpen }
        if (!view.suggested && partial != null) {
            Section("Marked by you")
            ListRow(settledLine(item, partial), icon = R.drawable.ic_circle_check, iconTint = Colors.muted, titleLines = 3) {
                AppButton("Undo") {
                    act.mark(tripId, item, null)
                    nav.close()
                }
            }
        }
        if (view.suggested) {
            ListRow("Suggested trip", meta = "keep it to settle its checklist", icon = R.drawable.ic_luggage, iconTint = Colors.muted) {
                AppButton("Keep trip", kind = ButtonKind.PRIMARY) {
                    act.keep(view, null, nav)
                    nav.close()
                }
            }
        }
        if (fixable) {
            InYourMail(fixes, view, phone, act, nav)
            Section("Fill it in")
            fixes.extensions.forEach { extension -> ExtendRow(extension, act, nav) }
            ListRow("Enter a booking", meta = "name and dates", icon = R.drawable.ic_pencil, minHeight = 48.dp, onClick = {
                nav.open(result.bookingToEnter(view))
            }) { Chevron() }
            Section("No booking needed")
            if (item == ChecklistItem.BEDS) {
                ListRow("Staying with someone", meta = "with a note", icon = R.drawable.ic_users, minHeight = 48.dp, onClick = {
                    note = "Staying with "
                    noteFocus.requestFocus()
                }) { Chevron() }
                val several = result.nights.size > 1
                ListRow(
                    if (several) "No bed those nights" else "No bed that night",
                    meta = "night bus, airport", icon = R.drawable.ic_moon, minHeight = 48.dp,
                    onClick = { settle(Mark.Kind.NOT_NEEDED) },
                ) { Chevron() }
            } else {
                ListRow("Not needed", meta = "nothing to book", icon = R.drawable.ic_x, minHeight = 48.dp, onClick = {
                    settle(Mark.Kind.NOT_NEEDED)
                }) { Chevron() }
            }
            ListRow("Mark handled", meta = "with or without a note", icon = R.drawable.ic_circle_check, minHeight = 48.dp, onClick = {
                settle(Mark.Kind.HANDLED, note)
            }) { Chevron() }
        }
    }
}

/** Bookings and mail the ledger already holds that could fill the hole; nothing at all when none could. */
@Composable
private fun InYourMail(fixes: Fixes, view: TripView, phone: Phone, act: Act, nav: Nav) {
    if (fixes.bookings.isEmpty() && fixes.mail.isEmpty()) return
    val today = Today
    val cities = PlaceNames
    Section("In your mail")
    fixes.bookings.forEach { booking ->
        ListRow(
            "${booking.name(cities)}, ${booking.whenText(today)}",
            meta = booking.sourceText(today) ?: "entered by hand",
            titleLines = 2,
            metaLines = 2,
            icon = typeIcon(booking.effective().type),
            minHeight = 48.dp,
            onClick = { nav.close(); nav.booking(booking.reservationId) },
        ) {
            AppButton("Add", kind = ButtonKind.PRIMARY) {
                act.addTo(view.trip, view.title, listOf(booking.reservationId))
                nav.close()
            }
        }
    }
    fixes.mail.forEach { mail ->
        ListRow(
            mail.subject,
            meta = listOfNotNull(mail.senderDomain, mail.receivedAt.receivedText(today), "not read").joinToString(", "),
            titleLines = 2,
            metaLines = 2,
            icon = R.drawable.ic_mail,
            minHeight = 48.dp,
            onClick = { nav.open(AppSheet.Mail(mail.messageKey)) },
        ) { AppButton("Open") { phone.openLink(mail.link) } }
    }
}

@Composable
private fun EvidenceRow(booking: Reservation, nav: Nav) {
    ListRow(
        booking.name(PlaceNames),
        meta = booking.whenText(Today),
        icon = typeIcon(booking.effective().type),
        onClick = { nav.close(); nav.booking(booking.reservationId) },
    ) { Chevron() }
}

@Composable
private fun ExtendRow(extension: Extension, act: Act, nav: Nav) {
    val today = Today
    val name = extension.stay.name(PlaceNames)
    val count = extension.nights.size
    ListRow(
        "Extend $name by ${if (count == 1) "a night" else nights(count)}",
        meta = "check-out ${spanText(extension.nights.first(), extension.checkOut.date, today, weekdays = false)}",
        icon = R.drawable.ic_repeat,
        minHeight = 48.dp,
        onClick = {
            act.edit("$name extended", extension.stay.reservationId, EditableField.END, extension.checkOut.render())
            nav.close()
        },
    ) { Chevron() }
}

/** The open nights one by one while they fit, beside what is already booked; otherwise the whole trip. */
@Composable
private fun ItemRibbon(view: TripView, result: ItemResult) {
    val cities = PlaceNames
    val first = result.nights.firstOrNull()
    val last = result.nights.lastOrNull()
    if (first == null || last == null || ChronoUnit.DAYS.between(first, last) >= NIGHTS_ONE_BY_ONE) {
        RibbonBar(view.ribbon, RibbonKind.BOOKING, words = { piece ->
            when (piece) {
                is RibbonPiece.Nights -> listOfNotNull(piece.city) + piece.words(cities)
                is RibbonPiece.NoBed -> piece.dayWords()
                else -> emptyList()
            }
        })
        return
    }
    val spare = NIGHTS_ONE_BY_ONE - ChronoUnit.DAYS.between(first, last)
    val days = generateSequence(first.minusDays(minOf(3, spare))) { it.plusDays(1) }.takeWhile { it <= last.plusDays(1) }
        .filter { day -> view.ribbon.any { it.isOn(day) } }.toList()
    val tones = cityTones(view.ribbon, Colors.cities)
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        days.forEach { day -> NightCell(day, view.ribbon.first { it.isOn(day) }, tones, Modifier.weight(1f)) }
    }
}

private fun RibbonPiece.isOn(day: LocalDate): Boolean = when (this) {
    is RibbonPiece.Nights -> day in nights
    is RibbonPiece.NoBed -> day in nights
    is RibbonPiece.Ride -> date == day
    else -> false
}

@Composable
private fun NightCell(
    day: LocalDate,
    piece: RibbonPiece,
    tones: Map<String?, androidx.compose.ui.graphics.Color>,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(Radius.bar)
    val frame = Modifier.fillMaxWidth().height(34.dp)
    val said = when (piece) {
        is RibbonPiece.Nights -> piece.city ?: "booked"
        is RibbonPiece.NoBed -> "no bed"
        is RibbonPiece.Ride -> piece.type.label
        else -> ""
    }
    val spoken = "${day.dayText(Today)}, $said"
    Column(modifier.clearAndSetSemantics { contentDescription = spoken }, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        when (piece) {
            is RibbonPiece.Nights -> Box(
                frame.background(tones[piece.city] ?: Colors.cities.first(), shape).padding(horizontal = 6.dp),
                contentAlignment = Alignment.CenterStart,
            ) { Line(day.dayOfMonth.toString(), Type.metaStrong, Colors.onTile) }
            is RibbonPiece.NoBed -> Box(frame.dashedBorder(Colors.gap), contentAlignment = Alignment.Center) {
                Line(day.dayOfMonth.toString(), Type.metaStrong, Colors.gap)
            }
            is RibbonPiece.Ride -> Box(frame.background(Colors.leg, shape), contentAlignment = Alignment.Center) {
                Glyph(typeIcon(piece.type), Colors.onTile, 14.dp)
            }
            else -> Unit
        }
        Meta(day.weekday())
    }
}

private fun ItemResult.heading(today: LocalDate): String {
    val first = nights.firstOrNull() ?: return title
    val last = nights.last()
    val unbroken = ChronoUnit.DAYS.between(first, last) == nights.size - 1L
    return when {
        nights.size == 1 -> "Bed, ${first.dayText(today)}"
        unbroken -> "Beds, ${spanText(first, last, today)}"
        else -> "${nights.size} beds, ${spanText(first, last, today)}"
    }
}

private fun ItemResult.subheading(view: TripView): String {
    if (!isOpen) return because ?: "done"
    if (nights.isEmpty()) return brief.ifBlank { "missing" }
    val city = view.ribbon.filterIsInstance<RibbonPiece.NoBed>().map { it.city }.distinct().singleOrNull()
    return listOfNotNull(city, "${nights(nights.size)} of ${view.nightCount} open").joinToString(", ")
}

/** The form opened on the kind of booking that would settle this, on the days it is missing. */
private fun ItemResult.bookingToEnter(view: TripView): AppSheet.AddBooking {
    val (type, from, to) = when (item) {
        ChecklistItem.BEDS -> Triple(ReservationType.LODGING, nights.firstOrNull(), nights.firstOrNull()?.let { runEnd(it) })
        ChecklistItem.GETTING_AROUND -> Triple(ReservationType.CAR, view.start, view.end)
        ChecklistItem.GETTING_BACK -> Triple(ReservationType.FLIGHT, view.end, null)
        ChecklistItem.GETTING_THERE -> Triple(ReservationType.FLIGHT, view.start, null)
        ChecklistItem.CONNECTIONS, null -> Triple(ReservationType.FLIGHT, null, null)
    }
    return AppSheet.AddBooking(view.key, type = type, start = from?.let { WallTime.date(it) }, end = to?.let { WallTime.date(it) })
}

/** The morning after the unbroken run of open nights that begins on [first]. */
private fun ItemResult.runEnd(first: LocalDate): LocalDate =
    generateSequence(first) { it.plusDays(1) }.first { it !in nights }

private const val NIGHTS_ONE_BY_ONE = 5L
