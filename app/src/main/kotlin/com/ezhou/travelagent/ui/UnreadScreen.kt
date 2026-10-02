package com.ezhou.travelagent.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import ledger.Actions
import ledger.TripView
import ledger.UnreadMail

/**
 * Mail that scored as travel and parsed to nothing, grouped by sender so the largest source of
 * noise is the first thing offered for ignoring.
 */
@Composable
fun UnreadScreen(unread: List<UnreadMail>, trips: List<TripView>, act: Act, onBack: () -> Unit) {
    val context = LocalContext.current
    var open by remember { mutableStateOf<String?>(null) }
    var entering by remember { mutableStateOf<UnreadMail?>(null) }
    val groups = remember(unread) {
        unread.groupBy { it.senderDomain.orEmpty() }.entries
            .sortedWith(compareByDescending<Map.Entry<String, List<UnreadMail>>> { it.value.size }.thenBy { it.key })
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Unread travel mail", onBack)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(Space.sibling),
        ) {
            if (unread.isEmpty()) item { Text("Nothing here yet.", style = Ink.type.body, color = Ink.colors.body) }
            items(groups, key = { it.key }) { (sender, mails) ->
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Eyebrow(sender.ifEmpty { "unknown sender" }, mails.size, modifier = Modifier.weight(1f))
                        if (sender.isNotEmpty()) {
                            AppButton("Ignore sender") { act { Actions.ignoreSender(it, sender) } }
                        }
                    }
                    PaperCard {
                        mails.forEach { mail ->
                            ListRow(
                                title = mail.subject,
                                trailing = { Value(mail.receivedAt.atZone(ZoneId.systemDefault()).format(RECEIVED)) },
                                onClick = { open = mail.messageKey },
                            )
                        }
                    }
                }
            }
        }
    }

    unread.firstOrNull { it.messageKey == open }?.let { mail ->
        Sheet(mail.subject, onDismiss = { open = null }) {
            Value(listOfNotNull(mail.senderDomain, mail.receivedAt.atZone(ZoneId.systemDefault()).format(RECEIVED)).joinToString(" · "))
            AppButton("Open email", Modifier.fillMaxWidth()) { openLink(context, mail.link) }
            AppButton("Enter details", Modifier.fillMaxWidth()) {
                open = null
                entering = mail
            }
            AppButton("Dismiss", Modifier.fillMaxWidth()) {
                act { Actions.dismissUnread(it, mail.messageKey) }
                open = null
            }
        }
    }
    entering?.let { mail ->
        BookingFormSheet(trips, tripId = null, prefill = mail, act = act) { entering = null }
    }
}

private val RECEIVED: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
