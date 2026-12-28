package com.ezhou.travelagent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.ezhou.travelagent.R
import ledger.Actions
import ledger.BookingStatus
import ledger.ChecklistItem
import ledger.DayRow
import ledger.ItemResult
import ledger.Reservation
import ledger.RibbonPiece
import ledger.TripDay
import ledger.TripView
import ledger.between
import ledger.bookings
import ledger.brief
import ledger.cellText
import ledger.countdown
import ledger.days
import ledger.isOpen
import ledger.nightCount
import ledger.outsideTrip
import ledger.setAside
import ledger.shortLabel
import ledger.spanText
import ledger.standing
import ledger.text
import ledger.weekday
import ledger.whenText

@Composable
fun TripScreen(view: TripView, sides: WindowInsets, act: Act, nav: Nav) {
    val stored = !view.suggested && !view.draft
    val days = view.days()
    val apart = view.setAside
    Column(Modifier.fillMaxSize()) {
        TripHeader(view, sides, nav)
        LazyColumn(
            Modifier.fillMaxSize().windowInsetsPadding(sides),
            contentPadding = PaddingValues(bottom = 20.dp),
        ) {
            item { ChecklistStrip(view) { nav.open(AppSheet.Item(view.key, it.id)) } }
            if (view.suggested) item {
                Column(Modifier.padding(horizontal = Space.side, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Meta("suggested from your bookings")
                    SuggestionButtons(
                        view,
                        onKeep = { act.keep(view, null, nav) },
                        onRename = { nav.open(AppSheet.KeepNamed(view.key)) },
                        onNotATrip = { nav.back(); act.notATrip(view) },
                    )
                }
            }
            if (view.draft) item { DraftActions(view, act, nav) }
            if (stored && view.pending.size > 1) item {
                Row(
                    Modifier.fillMaxWidth().ruleAbove().padding(start = Space.side, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Line("${bookings(view.pending.size)} to add", Type.rowSmall, modifier = Modifier.weight(1f))
                    TextAction("Add all") { act.addTo(view.trip, view.title, view.pending.map { it.reservationId }) }
                }
            }
            itemsIndexed(days) { _, day -> Day(day, view, act, nav) }
            if (stored && days.isEmpty()) item {
                ListRow("Nothing booked", meta = view.trip.destination, icon = R.drawable.ic_luggage, iconTint = Colors.muted) {
                    AppButton("Add booking", kind = ButtonKind.PRIMARY) { nav.open(AppSheet.AddBooking(view.key)) }
                }
            }
            if (stored) toDo(view, act, nav)
            if (apart.isNotEmpty()) {
                item { Section("Cancelled or replaced", apart.size.toString()) }
                items(apart, key = { it.reservationId }) { booking -> SetAsideRow(booking) { nav.booking(booking.reservationId) } }
            }
        }
    }
}

@Composable
private fun TripHeader(view: TripView, sides: WindowInsets, nav: Nav) {
    val today = Today
    val cities = PlaceNames
    Column(Modifier.fillMaxWidth().background(TripHead.background).windowInsetsPadding(sides)) {
        TopBar(
            view.title,
            onBack = nav.back,
            onTitle = {
                nav.open(
                    when {
                        view.suggested -> AppSheet.KeepNamed(view.key)
                        view.draft -> AppSheet.Plan(view.key)
                        else -> AppSheet.Rename(view.key)
                    },
                )
            },
            titleAction = if (view.draft) "Plan" else "Rename",
            color = TripHead.text,
        ) {
            if (!view.draft && !view.suggested) {
                IconAction(R.drawable.ic_ellipsis_vertical, "Trip actions", tint = TripHead.text) { nav.open(AppSheet.TripMenu(view.key)) }
            }
        }
        Column(
            Modifier.padding(start = Space.side, end = Space.side, bottom = 9.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val year = (view.end ?: view.start)?.year
                    val dates = view.spanText(today).let { if (year == null || it.endsWith(year.toString())) it else "$it $year" }
                    Meta(
                        listOfNotNull(dates, view.nightCount.takeIf { it > 0 }?.let(::nights)).joinToString(", "),
                        Modifier.weight(1f), TripHead.muted,
                    )
                    countdown(view.start, view.end, today)?.let { Line(it, Type.metaStrong, TripHead.text) }
                }
                val facts = listOfNotNull(
                    view.trip.destination?.takeIf { it.isNotBlank() && !view.title.contains(it, ignoreCase = true) },
                    if (view.draft) view.trip.holiday?.let { "draft for ${view.trip.name}" } ?: "draft" else null,
                )
                if (facts.isNotEmpty()) Meta(facts.joinToString(", "), color = TripHead.muted)
            }
            if (!view.draft) {
                RibbonBar(
                    view.ribbon, RibbonKind.HEAD,
                    words = { piece ->
                        when (piece) {
                            is RibbonPiece.Nights -> listOfNotNull(piece.city, piece.note).ifEmpty { piece.words(cities) }
                            is RibbonPiece.NoBed -> piece.dayWords()
                            else -> emptyList()
                        }
                    },
                    under = { piece ->
                        when (piece) {
                            is RibbonPiece.Nights -> piece.nights.first().dayOfMonth
                            is RibbonPiece.NoBed -> piece.nights.first().dayOfMonth
                            is RibbonPiece.Ride -> piece.date?.dayOfMonth
                            is RibbonPiece.NoRide -> (if (piece.item == ChecklistItem.GETTING_THERE) view.start else view.end)?.dayOfMonth
                            is RibbonPiece.Break -> piece.date?.dayOfMonth
                        }?.toString()
                    },
                )
            }
        }
    }
}

/** `20 to 22`, or `20`, by how much room there is. */
fun RibbonPiece.NoBed.dayWords(): List<String> {
    val first = nights.first().dayOfMonth
    val last = nights.last().dayOfMonth
    return if (nights.size == 1) listOf("$first") else listOf("$first to $last", nights.size.toString())
}

/** The five standing questions of a trip. Your own items are in [toDo]. */
@Composable
private fun ChecklistStrip(view: TripView, onItem: (ItemResult) -> Unit) {
    val items = view.checklist.items.filter { it.item != null }
    if (items.isEmpty()) return
    Column {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            items.forEachIndexed { index, item ->
                if (index > 0) Spacer(Modifier.width(1.dp).fillMaxHeight().background(Colors.line))
                ChecklistCell(view, item) { onItem(item) }
            }
        }
        Rule()
    }
}

@Composable
private fun RowScope.ChecklistCell(view: TripView, item: ItemResult, onClick: () -> Unit) {
    val spoken = item.spoken()
    Column(
        Modifier.weight(1f).clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = spoken
                onClick("Open") { onClick(); true }
            }
            .heightIn(min = 58.dp).padding(horizontal = 2.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Glyph(itemIcon(item), stateColor(item.state), 16.dp)
        Line(item.item!!.shortLabel, Type.tiny, Colors.muted, Modifier.padding(top = 2.dp))
        Line(view.cellText(item), Type.metaStrong, if (item.isOpen) stateColor(item.state) else Colors.text)
    }
}

@Composable
private fun DraftActions(view: TripView, act: Act, nav: Nav) {
    Row(Modifier.padding(horizontal = Space.side, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppButton("Plan trip", Modifier.weight(1f), ButtonKind.PRIMARY, height = 40.dp) { nav.open(AppSheet.Plan(view.key)) }
        AppButton(if (view.trip.holiday != null) "Skip this year" else "Discard draft", Modifier.weight(1f), height = 40.dp) {
            nav.back()
            act.skipDraft(view)
        }
    }
}

@Composable
private fun Day(day: TripDay, view: TripView, act: Act, nav: Nav) {
    val date = day.date
    Row(Modifier.fillMaxWidth().ruleAbove().padding(vertical = 4.dp)) {
        Column(
            Modifier.width(56.dp).padding(start = Space.side, top = 4.dp).semantics(mergeDescendants = true) {},
        ) {
            if (date == null) Meta("No\ndate", maxLines = 2)
            else {
                Meta(date.weekday())
                Line(date.dayOfMonth.toString(), Type.day)
            }
        }
        Column(Modifier.weight(1f)) {
            day.rows.forEach { row ->
                when (row) {
                    is DayRow.Booking -> BookingDayRow(row, view, act, nav)
                    is DayRow.NoBed -> GapRow(
                        R.drawable.ic_bed,
                        (if (row.unclear) "Bed unclear" else "No bed") + row.city?.let { " in $it" }.orEmpty(),
                        row.between(PlaceNames), row.unclear,
                    ) { nav.open(AppSheet.Item(view.key, ChecklistItem.BEDS.name)) }
                    is DayRow.NoRide -> {
                        val item = view.item(row.item)
                        val there = row.item == ChecklistItem.GETTING_THERE
                        GapRow(
                            R.drawable.ic_plane, if (there) "No way there" else "No way back",
                            item?.brief.orEmpty(), row.unclear,
                        ) { nav.open(AppSheet.Item(view.key, row.item.name)) }
                    }
                    is DayRow.Break -> GapRow(R.drawable.ic_repeat, "Links do not meet", row.text, unclear = false) {
                        nav.open(AppSheet.Item(view.key, ChecklistItem.CONNECTIONS.name))
                    }
                }
            }
        }
    }
}

@Composable
private fun BookingDayRow(row: DayRow.Booking, view: TripView, act: Act, nav: Nav) {
    val booking = row.reservation
    val text = booking.text(PlaceNames)
    val status = booking.effective().bookingStatus
    val outside = booking.outsideTrip(view.start, view.end)
    Row(
        Modifier.fillMaxWidth().clickable { nav.booking(booking.reservationId) }.heightIn(min = 40.dp)
            .padding(end = if (row.pending) 8.dp else Space.side, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Glyph(typeIcon(booking.effective().type), size = 17.dp)
        Column(Modifier.weight(1f)) {
            Line(text.title, Type.rowSmall)
            val detail = listOf(text.detail, if (outside) "outside trip dates" else "").filter { it.isNotEmpty() }.joinToString(", ")
            if (detail.isNotEmpty()) Meta(detail)
        }
        if (row.pending) {
            TextAction("Add", "Add ${text.title}") { act.addTo(view.trip, view.title, listOf(booking.reservationId)) }
        } else {
            Column(Modifier.widthIn(max = 116.dp), horizontalAlignment = Alignment.End) {
                if (status != BookingStatus.CONFIRMED) Tag(status.wire, Colors.soon)
                text.reference.forEach { Meta(it) }
            }
        }
    }
}

@Composable
private fun GapRow(icon: Int, title: String, detail: String, unclear: Boolean, onFix: () -> Unit) {
    val tint = if (unclear) Colors.soon else Colors.gap
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onFix).heightIn(min = 40.dp).padding(end = Space.side),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Glyph(icon, tint, 17.dp)
        Column(Modifier.weight(1f)) {
            Line(title, Type.rowSmall, tint)
            if (detail.isNotBlank()) Meta(detail, maxLines = 2)
        }
        AppButton("Fix", kind = ButtonKind.PRIMARY, height = 32.dp, onClick = onFix)
    }
}

@Composable
private fun SetAsideRow(booking: Reservation, onClick: () -> Unit) {
    ListRow(
        booking.text(PlaceNames).title,
        meta = booking.whenText(Today),
        icon = typeIcon(booking.effective().type),
        iconTint = Colors.muted,
        titleColor = Colors.muted,
        onClick = onClick,
    ) {
        booking.standing?.let { Tag(it) }
        Chevron()
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.toDo(view: TripView, act: Act, nav: Nav) {
    item {
        Row(Modifier.ruleAbove(), verticalAlignment = Alignment.CenterVertically) {
            Section("To do", modifier = Modifier.weight(1f))
            Row(
                Modifier.clickable(role = Role.Button) { nav.open(AppSheet.AddItem(view.key)) }.heightIn(min = Space.touch)
                    .padding(horizontal = Space.side),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Glyph(R.drawable.ic_plus, Colors.link, 14.dp)
                Line("Add item", Type.button, Colors.link)
            }
        }
    }
    items(view.checklist.items.filter { it.item == null }, key = { it.id }) { item -> ToDoRow(view, item, act) }
}

@Composable
private fun ToDoRow(view: TripView, item: ItemResult, act: Act) {
    val done = !item.isOpen
    Row(Modifier.fillMaxWidth().padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f)
                .toggleable(done, role = Role.Checkbox) { now -> act { Actions.setCustomItem(it, view.trip.id, item.id, now) } }
                .heightIn(min = Space.touch).padding(start = Space.side),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Glyph(itemIcon(item), if (done) Colors.ok else Colors.muted, 17.dp)
            Line(
                item.detail,
                if (done) Type.body.copy(textDecoration = TextDecoration.LineThrough) else Type.body,
                if (done) Colors.muted else Colors.text,
                maxLines = 2,
            )
        }
        IconAction(R.drawable.ic_x, "Remove ${item.detail}", tint = Colors.faint, size = 14.dp) {
            act.removeItem(view.trip.id, item.id, item.detail)
        }
    }
}
