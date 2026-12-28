package com.ezhou.travelagent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.ezhou.travelagent.R
import com.ezhou.travelagent.ScanState
import ledger.Dashboard
import ledger.InboxItem
import ledger.Precision
import ledger.Reservation
import ledger.ScanNews
import ledger.UnreadMail
import ledger.displayName
import ledger.fitText
import ledger.name
import ledger.route
import ledger.service
import ledger.stayCity
import ledger.whenText

/** What the scan found that needs an answer, then what it could not read, which can be left alone. */
@Composable
fun MailScreen(dashboard: Dashboard, lastScan: ScanNews?, phone: Phone, act: Act, nav: Nav) {
    val today = Today
    val asking = dashboard.asking
    val labelled = dashboard.labelled
    val unread = remember(dashboard) { dashboard.unread.filter { !it.flagged } }
    val senders = remember(unread) {
        unread.groupBy { it.senderDomain.orEmpty() }.entries
            .sortedWith(compareByDescending<Map.Entry<String, List<UnreadMail>>> { it.value.size }.thenBy { it.key })
    }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize()) {
        TopBar("Mail") {
            val status = when {
                phone.scan.isRunning -> scanStatus(phone.scan, lastScan, today)
                phone.scan is ScanState.Failed -> "Scan failed"
                lastScan != null -> "Gmail ${lastScan.stamp(today)}, ${lastScan.freshText()}"
                else -> "Not scanned yet"
            }
            Meta(status, Modifier.padding(end = 4.dp), if (phone.scan is ScanState.Failed) Colors.gap else Colors.muted)
            ScanAction(phone)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (asking.isNotEmpty()) {
                item { Section("To sort", asking.size.toString()) }
                items(asking, key = { it.key }) { entry ->
                    when (entry) {
                        is InboxItem.File -> FileCard(entry, dashboard, act, nav)
                        is InboxItem.Change -> ChangeCard(entry, act, nav)
                    }
                }
            }
            if (labelled.isNotEmpty()) {
                item { Section("Labelled Trip Ledger", labelled.size.toString()) }
                items(labelled, key = { it.messageKey }) { mail -> LabelledCard(mail, phone, act, nav) }
            }
            if (asking.isEmpty() && labelled.isEmpty()) item {
                if (lastScan != null) {
                    ListRow("Nothing to sort", meta = lastScanText(lastScan, today), icon = R.drawable.ic_circle_check, iconTint = Colors.ok, minHeight = 48.dp)
                } else {
                    ListRow("No mail read yet", icon = R.drawable.ic_mail, iconTint = Colors.muted, minHeight = 48.dp) {
                        if (phone.account is Account.None) AppButton("Connect", kind = ButtonKind.PRIMARY, onClick = phone.onConnect)
                    }
                }
            }
            if (senders.isNotEmpty()) {
                val from = if (senders.size == 1) "1 sender" else "${senders.size} senders"
                item { Section("Could not read", "${mails(unread.size)}, $from") }
                senders.forEach { (sender, mails) ->
                    item(key = "from:$sender") {
                        SenderRow(sender, mails, open == sender, act) { open = if (open == sender) null else sender }
                    }
                    if (open == sender) items(mails, key = { it.messageKey }) { mail ->
                        Row(Modifier.background(Colors.surface)) {
                            ListRow(mail.subject, meta = mail.receivedAt.receivedText(today), onClick = { nav.open(AppSheet.Mail(mail.messageKey)) }) {
                                Chevron()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AskBlock(icon: Int, title: String, detail: String, fit: String?, onClick: (() -> Unit)?, buttons: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().ruleAbove().then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick)).padding(top = 7.dp, bottom = 5.dp)) {
        Row(Modifier.padding(horizontal = Space.side), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Glyph(icon)
            Column(Modifier.weight(1f)) {
                Line(title, Type.row)
                Meta(detail)
                if (fit != null) Line(fit, Type.metaStrong, Colors.link)
            }
        }
        ButtonRow(Modifier.padding(horizontal = Space.side).padding(top = 2.dp), buttons)
    }
}

@Composable
private fun FileCard(entry: InboxItem.File, dashboard: Dashboard, act: Act, nav: Nav) {
    val booking = entry.reservation
    val id = booking.reservationId
    val cities = PlaceNames
    val shown = booking.effective()
    val name = booking.name(cities)
    val trip = entry.proposed?.let { proposed -> (dashboard.upcoming + dashboard.past).firstOrNull { it.trip.id == proposed.id } }
    val detail = listOfNotNull(
        booking.whenText(Today) + if (shown.isTimeless()) ", time not read" else "",
        booking.stayCity(cities).takeIf { !shown.type.isLeg },
        shown.parsed.provider?.takeIf { it.isNotBlank() && !name.contains(it, ignoreCase = true) },
    ).joinToString(", ")
    AskBlock(typeIcon(shown.type), name, detail, trip?.fitText(booking, cities), onClick = { nav.booking(id) }) {
        val proposed = entry.proposed
        if (proposed == null) {
            AppButton("Choose trip", kind = ButtonKind.PRIMARY) { nav.open(AppSheet.ChooseTrip(id)) }
        } else {
            val title = trip?.title ?: proposed.displayName
            val incomplete = shown.start == null || shown.isTimeless()
            AppButton(if (incomplete) "Add and edit" else "Add to $title", kind = ButtonKind.PRIMARY) {
                act.addTo(proposed, title, listOf(id))
                if (incomplete) nav.booking(id)
            }
            AppButton("Other trip") { nav.open(AppSheet.ChooseTrip(id)) }
        }
        AppButton("Not mine") { act.notMine(name, id) }
    }
}

/** A ride with a day and no hour: worth adding, and worth finishing. */
private fun Reservation.isTimeless(): Boolean = type.isLeg && start?.precision == Precision.DATE

@Composable
private fun ChangeCard(entry: InboxItem.Change, act: Act, nav: Nav) {
    val type = entry.newer.effective().type.label.lowercase()
    val mailed = entry.older.origin != null && entry.newer.origin != null
    Column(
        Modifier.fillMaxWidth().ruleAbove().padding(horizontal = Space.side).padding(top = 8.dp, bottom = 5.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Line(if (mailed) "Same $type, two mails" else "Same $type twice", Type.row)
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VersionTile("Older", entry.older, chosen = false, Modifier.weight(1f)) { nav.booking(entry.older.reservationId) }
            VersionTile("Newer", entry.newer, chosen = true, Modifier.weight(1f)) { nav.booking(entry.newer.reservationId) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppButton("Use the newer", Modifier.weight(1f), ButtonKind.PRIMARY) { act.useNewer(entry) }
            AppButton("Keep both", Modifier.weight(1f)) { act.keepBoth(entry) }
        }
    }
}

@Composable
private fun VersionTile(age: String, booking: Reservation, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val today = Today
    val shape = RoundedCornerShape(Radius.control)
    val leg = booking.effective().type.isLeg
    Column(
        modifier.fillMaxHeight().clip(shape).background(Colors.surface)
            .then(if (chosen) Modifier.border(1.5.dp, Colors.link, shape) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Line(listOfNotNull(age, booking.origin?.receivedAt?.receivedText(today)).joinToString(", "), Type.tiny, Colors.muted)
        Line((if (leg) booking.service else null) ?: booking.name(PlaceNames), Type.row, maxLines = 2)
        Line(booking.whenText(today), Type.meta)
        val place = if (leg) booking.route else booking.stayCity(PlaceNames)
        if (place != null) Meta(place)
    }
}

@Composable
private fun LabelledCard(mail: UnreadMail, phone: Phone, act: Act, nav: Nav) {
    AskBlock(
        R.drawable.ic_mail, mail.subject,
        listOfNotNull("Received ${mail.receivedAt.receivedText(Today)}", mail.senderDomain).joinToString(", "),
        fit = null, onClick = null,
    ) {
        AppButton("Enter details", kind = ButtonKind.PRIMARY) { nav.open(AppSheet.AddBooking(mail = mail.messageKey)) }
        AppButton("Open mail") { phone.openLink(mail.link) }
        AppButton("Not a booking") { act.dismissMail(mail.messageKey) }
    }
}

@Composable
private fun SenderRow(sender: String, mails: List<UnreadMail>, open: Boolean, act: Act, onToggle: () -> Unit) {
    val newest = mails.maxOf { it.receivedAt }.receivedText(Today)
    ListRow(
        sender.ifEmpty { "Unknown sender" },
        Modifier.semantics { stateDescription = if (open) "expanded" else "collapsed" }.heightIn(min = 42.dp),
        meta = "${mails(mails.size)}, newest $newest",
        metaLines = 2,
        titleLines = 2,
        icon = R.drawable.ic_mail,
        iconTint = Colors.muted,
        onClick = onToggle,
    ) {
        if (sender.isNotEmpty()) AppButton("Ignore sender") { act.ignoreSender(sender) }
        Box(Modifier.rotate(if (open) 90f else 0f)) { Chevron() }
    }
}
