package com.ezhou.travelagent.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ledger.Actions
import ledger.Filing
import ledger.Ledger
import ledger.UnreadMail
import ledger.headline
import ledger.usWhen

@Composable
fun HiddenScreen(ledger: Ledger, act: Act, onBack: () -> Unit) {
    val notMine = ledger.reservations
        .filter { it.filing == Filing.NOT_MINE }
        .sortedWith(compareBy({ it.effective().dateSpan?.start == null }, { it.effective().dateSpan?.start }, { it.reservationId }))
    val senders = ledger.ignoredSenders.sorted()
    val dismissed = ledger.unread
        .filter { it.state == UnreadMail.State.DISMISSED }
        .sortedByDescending { it.receivedAt }
    val empty = notMine.isEmpty() && senders.isEmpty() && dismissed.isEmpty()

    Column(Modifier.fillMaxSize()) {
        TopBar("Hidden", onBack)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(Space.sibling),
        ) {
            if (empty) item { Text("Nothing hidden.", style = Ink.type.body, color = Ink.colors.body) }
            if (notMine.isNotEmpty()) {
                item { Eyebrow("Not mine", notMine.size) }
                item {
                    PaperCard {
                        notMine.forEach { booking ->
                            ListRow(
                                title = booking.headline(),
                                meta = booking.usWhen(),
                                trailing = { Restore() },
                                onClick = { act { Actions.restoreNotMine(it, booking.reservationId) } },
                            )
                        }
                    }
                }
            }
            if (senders.isNotEmpty()) {
                item { Eyebrow("Ignored senders", senders.size) }
                item {
                    PaperCard {
                        senders.forEach { domain ->
                            ListRow(
                                title = domain,
                                trailing = { Restore() },
                                onClick = { act { Actions.unignoreSender(it, domain) } },
                            )
                        }
                    }
                }
            }
            if (dismissed.isNotEmpty()) {
                item { Eyebrow("Dismissed mail", dismissed.size) }
                item {
                    PaperCard {
                        dismissed.forEach { mail ->
                            ListRow(
                                title = mail.subject,
                                meta = mail.receivedAt.receivedDate(),
                                trailing = { Restore() },
                                onClick = { act { Actions.restoreDismissed(it, mail.messageKey) } },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Restore() {
    Text("Restore", style = Ink.type.control, color = Ink.colors.textAccent)
}
