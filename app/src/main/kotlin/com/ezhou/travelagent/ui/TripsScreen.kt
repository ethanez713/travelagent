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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.ezhou.travelagent.R
import com.ezhou.travelagent.ScanState
import ledger.Actions
import ledger.Dashboard
import ledger.NewsBooking
import ledger.ScanNews
import ledger.bookings
import ledger.name
import ledger.openWords
import ledger.spanText
import ledger.whenText

@Composable
fun TripsScreen(dashboard: Dashboard, homeUnset: Boolean, lastScan: ScanNews?, phone: Phone, act: Act, nav: Nav) {
    var pastOpen by rememberSaveable { mutableStateOf(false) }
    val suggested = dashboard.upcoming.filter { it.suggested }
    val listed = dashboard.upcoming.filter { !it.suggested }
    Column(Modifier.fillMaxSize()) {
        TopBar("Trips") {
            if (lastScan != null) Meta("Gmail ${lastScan.stamp(Today)}", Modifier.padding(end = 4.dp))
            ScanAction(phone)
            IconAction(R.drawable.ic_plus, "New trip") { nav.open(AppSheet.NewTrip) }
        }
        LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(), contentPadding = PaddingValues(bottom = 16.dp)) {
            item { Counts(dashboard, nav) }
            item { StatusCard(phone, homeUnset, lastScan, nav) }
            news(dashboard, act, nav)
            if (suggested.isNotEmpty()) {
                item { Section("Suggested from bookings") }
                items(suggested, key = { it.key }) { view ->
                    Box(Modifier.padding(bottom = 8.dp)) {
                        SuggestedCard(
                            view,
                            onOpen = { nav.trip(view.key) },
                            onKeep = { act.keep(view, null, nav) },
                            onRename = { nav.open(AppSheet.KeepNamed(view.key)) },
                            onNotATrip = { act.notATrip(view) },
                        )
                    }
                }
            }
            if (dashboard.upcoming.isEmpty()) item { NoTrips(dashboard.past.size, nav) }
            items(listed, key = { it.key }) { view ->
                if (view.draft) {
                    DraftRow(
                        view,
                        onOpen = { nav.trip(view.key) },
                        onSkip = { act.skipDraft(view) },
                        onPlan = { nav.open(AppSheet.Plan(view.key)) },
                    )
                } else {
                    TripCard(
                        view,
                        onOpen = { nav.trip(view.key) },
                        onItem = { nav.open(AppSheet.Item(view.key, it.id)) },
                        onPending = { nav.open(AppSheet.Pending(view.key)) },
                    )
                }
            }
            if (dashboard.past.isNotEmpty()) {
                item { PastHeader(dashboard.past.size, pastOpen) { pastOpen = !pastOpen } }
                if (pastOpen) {
                    items(dashboard.past, key = { it.key }) { view ->
                        ListRow(
                            view.title,
                            meta = listOf(view.spanText(Today), bookings(view.members.size)).joinToString(", "),
                            minHeight = 40.dp,
                            onClick = { nav.trip(view.key) },
                        ) { Chevron() }
                    }
                }
            }
        }
    }
}

@Composable
fun ScanAction(phone: Phone) {
    IconAction(R.drawable.ic_refresh_cw, "Scan Gmail", enabled = phone.canScan, onClick = phone.onScan)
}

@Composable
private fun Counts(dashboard: Dashboard, nav: Nav) {
    val trips = dashboard.upcoming.filter { !it.draft && !it.suggested }
    val toBook = trips.sumOf { view -> view.checklist.items.count { it.item != null && view.openWords(it) != null } }
    val toSort = dashboard.answersWanted
    val drafts = dashboard.upcoming.count { it.draft }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Space.side).padding(bottom = 7.dp).height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(Radius.strip)).background(Colors.surface),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Count(trips.size, "upcoming")
        Divider()
        Count(toBook, "to book", if (toBook > 0) Colors.gap else Colors.text)
        Divider()
        Count(toSort, "to sort", if (toSort > 0) Colors.gap else Colors.text) { nav.tab(Tab.MAIL) }
        Divider()
        Count(drafts, if (drafts == 1) "draft" else "drafts")
    }
}

@Composable
private fun Divider() = Spacer(Modifier.width(1.dp).fillMaxHeight().padding(vertical = 6.dp).background(Colors.line))

@Composable
private fun RowScope.Count(count: Int, label: String, color: Color = Colors.text, onClick: (() -> Unit)? = null) {
    Column(
        Modifier.weight(1f)
            .then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick))
            .semantics(mergeDescendants = true) {}
            .heightIn(min = 42.dp).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Line(count.toString(), Type.row, color)
        Line(label, Type.tiny, Colors.muted)
    }
}

private class Status(
    val icon: Int,
    val tint: Color,
    val title: String,
    val detail: String,
    val action: String?,
    val primary: Boolean,
    val onAction: () -> Unit,
)

/** Whatever stands between you and a current list: the scan, the sign-in, the home airport. */
@Composable
private fun StatusCard(phone: Phone, homeUnset: Boolean, lastScan: ScanNews?, nav: Nav) {
    val today = Today
    val last = lastScanText(lastScan, today)
    val scan = phone.scan
    val rows = listOfNotNull(
        when (val account = phone.account) {
            is Account.None -> Status(
                R.drawable.ic_mail, if (account.problem == null) Colors.link else Colors.gap, "Gmail not connected",
                account.problem ?: "read only, on this phone", "Connect", true, phone.onConnect,
            )
            is Account.Unreadable -> Status(
                R.drawable.ic_triangle_alert, Colors.gap, "Sign-in could not be read", account.message, "Try again", true, phone.onRetryAccount,
            )
            Account.Loading, is Account.Connected -> null
        },
        when {
            scan == ScanState.WaitingForNetwork ->
                Status(R.drawable.ic_wifi, Colors.soon, "Waiting for network", last, null, false) {}
            scan !is ScanState.Failed || scan.why == ScanState.Reason.NOT_CONNECTED -> null
            scan.why == ScanState.Reason.ACCESS_EXPIRED ->
                Status(R.drawable.ic_triangle_alert, Colors.gap, "Google access expired", last, "Reconnect", true, phone.onConnect)
            scan.why == ScanState.Reason.OFFLINE ->
                Status(R.drawable.ic_wifi, Colors.gap, "Offline", "scan cut short, $last", "Retry", false, phone.onScan)
            scan.why == ScanState.Reason.SOME_UNFETCHED ->
                Status(R.drawable.ic_triangle_alert, Colors.gap, "Some mail not read", scan.message, "Retry", false, phone.onScan)
            else -> Status(R.drawable.ic_triangle_alert, Colors.gap, "Scan failed", scan.message, "Retry", false, phone.onScan)
        },
        if (!homeUnset) null
        else Status(R.drawable.ic_house, Colors.link, "Home not set", "decides getting there and back", "Set home", false) {
            nav.open(AppSheet.AddHome)
        },
    )
    if (scan is ScanState.Running) ScanProgress(scan)
    if (rows.isEmpty()) return
    Card(Modifier.padding(start = Space.side, end = Space.side, bottom = 8.dp)) {
        rows.forEachIndexed { index, row -> StatusRow(row, rule = index > 0) }
    }
}

@Composable
private fun StatusRow(row: Status, rule: Boolean) {
    ListRow(row.title, meta = row.detail, metaLines = 2, icon = row.icon, iconTint = row.tint, minHeight = 52.dp, side = 12.dp, rule = rule) {
        if (row.action != null) AppButton(row.action, kind = if (row.primary) ButtonKind.PRIMARY else ButtonKind.SECONDARY, onClick = row.onAction)
    }
}

@Composable
private fun ScanProgress(scan: ScanState.Running) {
    val known = scan.total > 0
    val part = if (known) (scan.fetched.toFloat() / scan.total).coerceIn(0f, 1f) else 0f
    Card(Modifier.padding(start = Space.side, end = Space.side, bottom = 8.dp)) {
        Column(
            Modifier.semantics(mergeDescendants = true) {}.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Line("Reading Gmail", Type.rowSmall, modifier = Modifier.weight(1f))
                if (known) Meta("${scan.fetched} of ${scan.total} mails")
            }
            Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Colors.control)) {
                Spacer(Modifier.fillMaxWidth(part).fillMaxHeight().background(Colors.link))
            }
        }
    }
}

@Composable
private fun NoTrips(past: Int, nav: Nav) {
    Card(Modifier.padding(start = Space.side, end = Space.side, bottom = 8.dp)) {
        val detail = when (past) {
            0 -> "no past trips"
            1 -> "1 past trip"
            else -> "$past past trips"
        }
        ListRow("No upcoming trips", meta = detail, icon = R.drawable.ic_luggage, iconTint = Colors.muted, minHeight = 52.dp, side = 12.dp, rule = false) {
            AppButton("New trip", kind = ButtonKind.PRIMARY) { nav.open(AppSheet.NewTrip) }
        }
    }
}

private fun LazyListScope.news(dashboard: Dashboard, act: Act, nav: Nav) {
    val unread = dashboard.newsUnread.size
    if (dashboard.news.isEmpty() && unread == 0) return
    item {
        Section("New from the last scan", action = {
            Box(Modifier.padding(end = 8.dp)) { TextAction("Clear", "Clear what is new") { act { Actions.clearScanNews(it) } } }
        })
    }
    item {
        Card(Modifier.padding(start = Space.side, end = Space.side, bottom = 8.dp)) {
            dashboard.news.forEachIndexed { index, row -> NewsRow(row, index > 0, nav) }
            if (unread > 0) {
                ListRow(
                    if (unread == 1) "1 mail not read" else "$unread mails not read",
                    icon = R.drawable.ic_mail, side = 12.dp, rule = dashboard.news.isNotEmpty(),
                    onClick = { nav.tab(Tab.MAIL) },
                ) { Chevron() }
            }
        }
    }
}

@Composable
private fun NewsRow(row: NewsBooking, rule: Boolean, nav: Nav) {
    val booking = row.reservation
    ListRow(
        booking.name(PlaceNames),
        meta = "${booking.whenText(Today)}, ${row.where}",
        metaLines = 2,
        icon = typeIcon(booking.effective().type),
        side = 12.dp,
        rule = rule,
        onClick = { nav.booking(booking.reservationId) },
    ) { Chevron() }
}

@Composable
private fun PastHeader(count: Int, open: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().ruleAbove().clickable(role = Role.Button, onClick = onToggle)
            .semantics(mergeDescendants = true) { stateDescription = if (open) "expanded" else "collapsed" }
            .heightIn(min = 40.dp).padding(horizontal = Space.side),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Line("Past trips", Type.rowSmall, modifier = Modifier.weight(1f))
        Meta(count.toString())
        Box(Modifier.rotate(if (open) 180f else 0f)) { Glyph(R.drawable.ic_chevron_down, Colors.faint, 16.dp) }
    }
}
