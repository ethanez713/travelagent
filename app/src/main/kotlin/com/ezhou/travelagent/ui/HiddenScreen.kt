package com.ezhou.travelagent.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ezhou.travelagent.R
import java.time.LocalDate
import ledger.Actions
import ledger.Cities
import ledger.Filing
import ledger.HolidayDrafts
import ledger.Ledger
import ledger.UnreadMail
import ledger.dayText
import ledger.name
import ledger.whenText

/** One thing you told the app to stop showing, and how to have it back. */
class HiddenRow(val key: String, val title: String, val detail: String?, val restore: (Ledger) -> Ledger)

fun hiddenRows(list: HiddenList, ledger: Ledger, today: LocalDate, cities: Cities): List<HiddenRow> = when (list) {
    HiddenList.NOT_MINE -> ledger.reservations.filter { it.filing == Filing.NOT_MINE }
        .sortedWith(compareBy({ it.effective().dateSpan?.start == null }, { it.effective().dateSpan?.start }, { it.reservationId }))
        .map { booking ->
            HiddenRow(booking.reservationId, booking.name(cities), booking.whenText(today)) {
                Actions.restoreNotMine(it, booking.reservationId)
            }
        }
    HiddenList.SENDERS -> ledger.ignoredSenders.sorted().map { domain ->
        HiddenRow(domain, domain, null) { Actions.unignoreSender(it, domain) }
    }
    HiddenList.MAIL -> ledger.unread.filter { it.state == UnreadMail.State.DISMISSED }.sortedByDescending { it.receivedAt }
        .map { mail ->
            val from = listOfNotNull(mail.senderDomain, mail.receivedAt.receivedText(today)).joinToString(", ")
            HiddenRow(mail.messageKey, mail.subject, from) { Actions.restoreDismissed(it, mail.messageKey) }
        }
    HiddenList.HOLIDAYS -> HolidayDrafts.skipped(ledger.settings.holidays, ledger.skippedHolidays, today).map { skipped ->
        HiddenRow(skipped.key, skipped.holiday.name, skipped.date.dayText(today)) { Actions.restoreHoliday(it, skipped.key) }
    }
}

@Composable
fun HiddenScreen(list: HiddenList, ledger: Ledger, act: Act, nav: Nav) {
    val rows = hiddenRows(list, ledger, Today, PlaceNames)
    Column(Modifier.fillMaxSize()) {
        TopBar(list.label, nav.back) { Meta(rows.size.toString(), Modifier.padding(end = 10.dp)) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (rows.isEmpty()) item { ListRow("Nothing hidden", icon = R.drawable.ic_circle_check, iconTint = Colors.muted) }
            items(rows, key = { it.key }) { row ->
                ListRow(row.title, meta = row.detail) {
                    TextAction("Restore", "Restore ${row.title}") { act(row.restore) }
                }
            }
        }
    }
}
