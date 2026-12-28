package com.ezhou.travelagent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ezhou.travelagent.R
import ledger.ItemResult
import ledger.Reservation
import ledger.RibbonPiece
import ledger.TripView
import ledger.bookings
import ledger.countdown
import ledger.dayText
import ledger.isOpen
import ledger.name
import ledger.nightCount
import ledger.spanText

private fun RibbonPiece.cardWords(cities: ledger.Cities): List<String> = when (this) {
    is RibbonPiece.Nights -> words(cities)
    is RibbonPiece.NoBed -> {
        val state = if (unclear) "bed unclear" else "no bed"
        listOf("$state, ${nights(nights.size)}", nights(nights.size), nights.size.toString())
    }
    else -> emptyList()
}

/** `8 nights, 1 to do`: how long, and your own items still open. */
private fun TripView.lengthText(): String {
    val toDo = checklist.items.count { it.item == null && it.isOpen }
    return listOfNotNull(
        nightCount.takeIf { it > 0 }?.let(::nights),
        if (toDo > 0) "$toDo to do" else null,
    ).joinToString(", ")
}

@Composable
fun TripCard(view: TripView, onOpen: () -> Unit, onItem: (ItemResult) -> Unit, onPending: () -> Unit) {
    val cities = PlaceNames
    Column(
        Modifier.fillMaxWidth().ruleAbove().clickable(onClickLabel = "Open trip", onClick = onOpen)
            .padding(horizontal = Space.side, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Line(view.title, Type.card, modifier = Modifier.weight(1f))
                countdown(view.start, view.end, Today)?.let { Line(it, Type.metaStrong, countdownColor(view)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Meta(view.spanText(Today), Modifier.weight(1f))
                Meta(view.lengthText())
            }
        }
        TripRibbon(view, RibbonKind.CARD, words = { it.cardWords(cities) }, onItem = onItem)
        if (view.pending.isNotEmpty()) PendingStrip(view.pending, onPending)
    }
}

@Composable
private fun PendingStrip(pending: List<Reservation>, onClick: () -> Unit) {
    val cities = PlaceNames
    val today = Today
    Row(
        Modifier.fillMaxWidth().overhang(28.dp).clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 28.dp).clip(RoundedCornerShape(Radius.control)).background(Colors.surface)
                .padding(horizontal = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Glyph(R.drawable.ic_plus, Colors.link, 14.dp)
            Line("${bookings(pending.size)} to add", Type.metaStrong)
            Meta(
                pending.joinToString(", ") { booking ->
                    listOfNotNull(
                        booking.shortName(cities),
                        booking.effective().dateSpan?.start?.dayText(today)?.substringAfter(' '),
                    ).joinToString(" ")
                },
                Modifier.weight(1f).padding(start = 8.dp),
            )
        }
    }
}

@Composable
fun DraftRow(view: TripView, onOpen: () -> Unit, onSkip: () -> Unit, onPlan: () -> Unit) {
    val today = Today
    Row(
        Modifier.fillMaxWidth().ruleAbove().clickable(onClickLabel = "Open draft", onClick = onOpen).heightIn(min = 46.dp)
            .padding(start = Space.side, end = Space.side),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Line(view.title, Type.cardSmall, modifier = Modifier.weight(1f, fill = false), maxLines = 2)
                Tag("draft")
            }
            val from = view.start
            val to = view.end
            val dates = if (from != null && to != null) spanText(from, to, today, weekdays = false) else view.spanText(today)
            Meta(listOfNotNull(dates, countdown(from, to, today), view.trip.destination?.takeIf { it.isNotBlank() }).joinToString(", "))
        }
        AppButton("Skip", height = 32.dp, onClick = onSkip)
        AppButton("Plan", kind = ButtonKind.PRIMARY, height = 32.dp, onClick = onPlan)
    }
}

/** A trip the app put together from unfiled bookings, waiting to be kept. */
@Composable
fun SuggestedCard(view: TripView, onOpen: () -> Unit, onKeep: () -> Unit, onRename: () -> Unit, onNotATrip: () -> Unit) {
    val cities = PlaceNames
    Card(Modifier.padding(horizontal = Space.side)) {
        Column(
            Modifier.clickable(onClickLabel = "Open suggestion", onClick = onOpen).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Line(view.title, Type.card, modifier = Modifier.weight(1f))
                Meta("${view.spanText(Today)}, ${bookings(view.members.size)}")
            }
            TripRibbon(view, RibbonKind.CARD, words = { it.cardWords(cities) })
            SuggestionButtons(view, onKeep, onRename, onNotATrip)
        }
    }
}

@Composable
fun SuggestionButtons(view: TripView, onKeep: () -> Unit, onRename: () -> Unit, onNotATrip: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AppButton("Keep trip", Modifier.weight(1f), ButtonKind.PRIMARY, onClick = onKeep)
        AppButton("Rename", Modifier.weight(1f), onClick = onRename)
        AppButton("Not a trip", Modifier.weight(1f), onClick = onNotATrip)
    }
}

/** `Ferry`, `Fern Hotel`: enough to recognise it by when several share a line. */
private fun Reservation.shortName(cities: ledger.Cities): String {
    val type = effective().type
    return if (type.isLeg || type == ledger.ReservationType.CAR) type.label else name(cities)
}
