package com.ezhou.travelagent.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import com.ezhou.travelagent.R
import com.ezhou.travelagent.ScanWorker
import java.time.LocalDate
import ledger.Actions
import ledger.Dashboard
import ledger.ItemResult
import ledger.ReservationType
import ledger.ScanNews
import ledger.TripView
import ledger.because
import ledger.bookings
import ledger.brief
import ledger.countdown
import ledger.displayName
import ledger.headline
import ledger.monthsOut
import ledger.title
import ledger.usDateLine
import ledger.usWhen

private sealed interface HomeSheet {
    data class Item(val trip: String, val item: String) : HomeSheet
    data class Sort(val key: String) : HomeSheet
    data class Flagged(val key: String) : HomeSheet
    data class Pending(val trip: String) : HomeSheet
    data class AddBooking(val trip: String, val startAs: ReservationType) : HomeSheet
    data class Plan(val trip: String) : HomeSheet
    data object NewTrip : HomeSheet
}

@Composable
fun HomeScreen(
    dashboard: Dashboard,
    homeUnset: Boolean,
    scan: WorkInfo?,
    lastScan: ScanNews?,
    today: LocalDate,
    mode: Int,
    onMode: (Int) -> Unit,
    pastOpen: Boolean,
    onPastOpen: (Boolean) -> Unit,
    act: Act,
    onTrip: (String) -> Unit,
    onBooking: (String) -> Unit,
    onUnread: () -> Unit,
    onSettings: () -> Unit,
) {
    val context = LocalContext.current
    var sheet by remember { mutableStateOf<HomeSheet?>(null) }

    Column(Modifier.fillMaxSize()) {
        TopBar("Trips") {
            IconAction(R.drawable.ic_refresh_cw, "Scan Gmail", enabled = !scan.isRunning) { ScanWorker.start(context) }
            IconAction(R.drawable.ic_plus, "New trip") { sheet = HomeSheet.NewTrip }
            IconAction(R.drawable.ic_settings, "Settings", onClick = onSettings)
        }
        Segmented(listOf("List", "Calendar"), mode, Modifier.padding(horizontal = Space.gutter), onMode)
        if (mode == HOME_CALENDAR) CalendarView(dashboard.upcoming, dashboard.past, today, onTrip)
        else LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(Space.sibling),
        ) {
            item { ScanLine(scan, lastScan) }
            if (homeUnset) item { HomePrompt(act) }

            val flagged = dashboard.unread.filter { it.flagged }
            if (flagged.isNotEmpty()) {
                item { Eyebrow("Labelled in Gmail", flagged.size) }
                item {
                    PaperCard {
                        flagged.forEach { mail ->
                            ListRow(
                                title = mail.subject,
                                leading = { Glyph(R.drawable.ic_mail) },
                                meta = mail.receivedAt.receivedLabel(),
                                trailing = { Chevron() },
                                onClick = { sheet = HomeSheet.Flagged(mail.messageKey) },
                            )
                        }
                    }
                }
            }

            val fresh = dashboard.news.size + if (dashboard.newsUnread.isNotEmpty()) 1 else 0
            if (fresh > 0) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { Eyebrow("New from the last scan", fresh) }
                        Box(
                            Modifier.clickable { act { Actions.clearScanNews(it) } }.heightIn(min = Space.touch),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "Clear",
                                Modifier.padding(horizontal = 4.dp),
                                style = Ink.type.control,
                                color = Ink.colors.textAccent,
                            )
                        }
                    }
                }
                item {
                    PaperCard {
                        dashboard.news.forEach { row ->
                            val booking = row.reservation
                            ListRow(
                                title = booking.headline(),
                                leading = { Glyph(typeIcon(booking.effective().type)) },
                                meta = "${booking.usWhen()} · ${row.where}",
                                trailing = { Chevron() },
                                onClick = { onBooking(booking.reservationId) },
                            )
                        }
                        if (dashboard.newsUnread.isNotEmpty()) {
                            val count = dashboard.newsUnread.size
                            ListRow(
                                title = if (count == 1) "1 mail the app couldn't read" else "$count mails the app couldn't read",
                                leading = { Glyph(R.drawable.ic_mail) },
                                trailing = { Chevron() },
                                onClick = onUnread,
                            )
                        }
                    }
                }
            }

            if (dashboard.toSort.isNotEmpty()) {
                item { Eyebrow("To sort", dashboard.toSort.size) }
                item {
                    PaperCard {
                        dashboard.toSort.forEach { entry ->
                            ListRow(
                                title = entry.headline(),
                                leading = { Glyph(typeIcon(entry.leadType())) },
                                meta = entry.metaLine(),
                                trailing = { Chevron() },
                                onClick = { sheet = HomeSheet.Sort(entry.key) },
                            )
                        }
                    }
                }
            }

            item { Eyebrow("Upcoming", dashboard.upcoming.size) }
            if (dashboard.upcoming.isEmpty()) {
                item {
                    PaperCard {
                        Text("No trips planned.", style = Ink.type.body, color = Ink.colors.body)
                        AppButton("New trip", Modifier.fillMaxWidth(), ButtonKind.PRIMARY) { sheet = HomeSheet.NewTrip }
                    }
                }
            }
            items(dashboard.upcoming, key = { it.key }) { view ->
                TripCard(
                    view = view,
                    today = today,
                    onOpen = { onTrip(view.key) },
                    onItem = { item -> if (view.suggested) onTrip(view.key) else sheet = HomeSheet.Item(view.key, item.id) },
                    onKeep = { act { Actions.acceptSuggestion(it, view.suggestion()) } },
                    onPending = { sheet = HomeSheet.Pending(view.key) },
                    onPlan = { sheet = HomeSheet.Plan(view.key) },
                    onSkip = { act { Actions.skipHoliday(it, view.trip.holiday!!) } },
                )
            }

            if (dashboard.past.isNotEmpty()) {
                item { Eyebrow("Past", dashboard.past.size, expanded = pastOpen) { onPastOpen(!pastOpen) } }
                if (pastOpen) {
                    item {
                        PaperCard {
                            dashboard.past.forEach { view ->
                                ListRow(
                                    title = view.trip.displayName,
                                    meta = "${view.usDateLine()} · ${bookings(view.members.size)}",
                                    trailing = { Chevron() },
                                    onClick = { onTrip(view.key) },
                                )
                            }
                        }
                    }
                }
            }

            if (dashboard.unreadCount > 0) {
                item {
                    ListRow(
                        title = "Travel mail the app couldn't read",
                        leading = { Glyph(R.drawable.ic_mail) },
                        trailing = {
                            Value(dashboard.unreadCount.toString())
                            Chevron()
                        },
                        onClick = onUnread,
                    )
                }
            }
        }
    }

    when (val open = sheet) {
        null -> Unit
        HomeSheet.NewTrip -> TripFormSheet(null, act) { sheet = null }
        is HomeSheet.Plan -> {
            val view = dashboard.trip(open.trip)?.takeIf { it.draft }
            if (view == null) sheet = null else TripFormSheet(view.trip, act, draft = true) { sheet = null }
        }
        is HomeSheet.Pending -> {
            val view = dashboard.trip(open.trip)?.takeIf { it.pending.isNotEmpty() }
            if (view == null) sheet = null else PendingSheet(view, act) { sheet = null }
        }
        is HomeSheet.Item -> {
            val view = dashboard.trip(open.trip)
            val item = view?.checklist?.items?.firstOrNull { it.id == open.item }
            if (view == null || item == null) sheet = null
            else ItemSheet(
                view, item, act,
                onBooking = { sheet = null; onBooking(it) },
                onAdd = { sheet = HomeSheet.AddBooking(open.trip, it) },
            ) { sheet = null }
        }
        is HomeSheet.AddBooking -> {
            val view = dashboard.trip(open.trip)
            if (view == null) sheet = null
            else BookingFormSheet(listOf(view), view.trip.id, prefill = null, act = act, startAs = open.startAs) { sheet = null }
        }
        is HomeSheet.Sort -> {
            val entry = dashboard.toSort.firstOrNull { it.key == open.key }
            if (entry == null) sheet = null
            else SortSheet(
                item = entry,
                trips = (dashboard.upcoming + dashboard.past).filter { !it.suggested && !it.draft },
                suggestionFor = { trip -> dashboard.upcoming.firstOrNull { it.suggested && it.trip.id == trip.id } },
                act = act,
                onBooking = { sheet = null; onBooking(it) },
            ) { sheet = null }
        }
        is HomeSheet.Flagged -> {
            val mail = dashboard.unread.firstOrNull { it.messageKey == open.key && it.flagged }
            if (mail == null) sheet = null
            else BookingFormSheet(
                // A booking for a trip already over needs no choosing: the past files itself.
                trips = dashboard.upcoming.filter { !it.suggested && !it.draft },
                tripId = null,
                prefill = mail,
                act = act,
            ) { sheet = null }
        }
    }
}

@Composable
private fun ScanLine(scan: WorkInfo?, news: ScanNews?) {
    val failed = scan?.state == WorkInfo.State.FAILED
    Text(
        scanStatus(scan, news),
        style = if (failed) Ink.type.bodyStrong else Ink.type.monoCaption,
        color = if (failed) Ink.colors.textDanger else Ink.colors.faint,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun HomePrompt(act: Act) {
    var text by remember { mutableStateOf("") }
    PaperCard {
        Column(verticalArrangement = Arrangement.spacedBy(Space.sibling)) {
            Text("Where is home?", style = Ink.type.cardTitle, color = Ink.colors.heading)
            Text(
                "Getting there and getting back are judged against it.",
                style = Ink.type.bodySmall,
                color = Ink.colors.muted,
            )
            Field("Airport codes or cities", text, { text = it }, placeholder = "ORD, MDW, MKE, Chicago")
            AppButton("Save home", Modifier.fillMaxWidth(), ButtonKind.PRIMARY, enabled = text.isNotBlank()) {
                val places = splitPlaces(text)
                act { Actions.setHome(it, places) }
            }
        }
    }
}

@Composable
private fun TripCard(
    view: TripView,
    today: LocalDate,
    onOpen: () -> Unit,
    onItem: (ItemResult) -> Unit,
    onKeep: () -> Unit,
    onPending: () -> Unit,
    onPlan: () -> Unit,
    onSkip: () -> Unit,
) {
    val open = view.checklist.items.filter { it.isOpen }
    val finished = view.checklist.items.filter { !it.isOpen }
    var doneOpen by rememberSaveable(view.key) { mutableStateOf(false) }
    PaperCard(tentative = view.suggested || view.draft) {
        Column(
            Modifier.fillMaxWidth().clickable(onClick = onOpen).heightIn(min = Space.touch),
            verticalArrangement = Arrangement.spacedBy(Space.tight, Alignment.CenterVertically),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    view.trip.displayName,
                    Modifier.weight(1f),
                    style = Ink.type.cardTitle,
                    color = Ink.colors.heading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (view.suggested) Tag("suggested")
                if (view.draft) Tag("draft")
                if (view.total > 0 && !view.draft) Value("${view.done} of ${view.total}", Ink.colors.body)
            }
            val months = view.monthsOut(today)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Value(view.usDateLine())
                countdown(view.start, view.end, today)?.let { until ->
                    Value("·", Ink.colors.faint)
                    if (months != null) MonthBadge(until, months) else Value(until)
                }
            }
            val where = view.trip.destination?.takeIf { view.draft && it.isNotBlank() }
            if (where != null) Value(where)
        }
        if (view.draft) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sibling)) {
                AppButton("Plan trip", Modifier.weight(1f), ButtonKind.PRIMARY, onClick = onPlan)
                AppButton("Skip", Modifier.weight(1f), onClick = onSkip)
            }
        }
        if (!view.draft) open.forEach { item ->
            ListRow(
                title = item.title,
                leading = { StateMark(item.state) },
                minHeight = CARD_ROW_HEIGHT,
                trailing = if (item.item != null) ({ Value(item.brief, modifier = Modifier.widthIn(max = 190.dp)) }) else null,
                onClick = { onItem(item) },
            )
        }
        if (view.pending.isNotEmpty()) {
            if (view.suggested) {
                AppButton("Keep trip · ${bookings(view.pending.size)}", Modifier.fillMaxWidth(), onClick = onKeep)
            } else {
                ListRow(
                    title = "${bookings(view.pending.size)} to add",
                    minHeight = CARD_ROW_HEIGHT,
                    leading = { Glyph(R.drawable.ic_plus, Ink.colors.textAccent) },
                    trailing = { Chevron() },
                    onClick = onPending,
                )
            }
        }
        if (!view.draft && finished.isNotEmpty()) {
            Eyebrow("Done", finished.size, expanded = doneOpen) { doneOpen = !doneOpen }
            if (doneOpen) {
                finished.forEach { item ->
                    ListRow(title = item.title, leading = { StateMark(item.state) }, meta = item.because)
                }
            }
        }
    }
}

fun splitPlaces(text: String): List<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }

private val CARD_ROW_HEIGHT = 24.dp
const val HOME_LIST = 0
private const val HOME_CALENDAR = 1
