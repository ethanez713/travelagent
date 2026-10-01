package com.ezhou.travelagent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import java.time.LocalDate
import kotlinx.coroutines.launch
import ledger.Actions
import ledger.Dashboard
import ledger.InboxItem
import ledger.ItemResult
import ledger.PlaceDirectory
import ledger.TripView
import ledger.label
import ledger.oneLine

/** The interim screen: read-only apart from scanning and setting home. R4 replaces it. */
@Composable
fun DashboardScreen(email: String, repository: LedgerRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ledger by repository.state.collectAsStateWithLifecycle()
    val dashboard = remember(ledger) { Dashboard.of(ledger, LocalDate.now(), PlaceDirectory.airports) }
    val scans by WorkManager.getInstance(context)
        .getWorkInfosForUniqueWorkFlow(ScanWorker.NAME)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val scan = scans.lastOrNull()
    val running = scan?.state == WorkInfo.State.RUNNING || scan?.state == WorkInfo.State.ENQUEUED

    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(email, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { ScanWorker.start(context) }, enabled = !running) { Text("Scan") }
                    Text(scanStatus(scan), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    "${dashboard.inbox.size} in inbox · ${dashboard.unreadCount} unread travel emails",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (ledger.settings.homePlaces.isEmpty()) {
            item {
                HomeSetup { home -> scope.launch { repository.update { Actions.setHome(it, home) } } }
            }
        }
        section("Upcoming")
        dashboard.upcoming.forEach { trip -> item { TripCard(trip) } }
        section("Inbox")
        dashboard.inbox.forEach { entry -> item { Text(inboxLine(entry), style = MaterialTheme.typography.bodySmall) } }
        section("Past")
        dashboard.past.forEach { trip ->
            item {
                Text(
                    "${trip.trip.name} · ${trip.start ?: "?"} → ${trip.end ?: "?"} · ${trip.members.size} bookings",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun HomeSetup(onSave: (List<String>) -> Unit) {
    var text by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Where is home? Airport codes or a city, comma-separated — ORD, MDW, MKE, Chicago.")
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = true)
        Button(
            onClick = { onSave(text.split(',').map { it.trim() }.filter { it.isNotEmpty() }) },
            enabled = text.isNotBlank(),
        ) { Text("Save home") }
    }
}

@Composable
private fun TripCard(trip: TripView) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            trip.trip.name + if (trip.suggested) " (suggested)" else "",
            fontWeight = FontWeight.Bold,
        )
        Text(
            "${trip.start ?: "?"} → ${trip.end ?: "?"} · ${trip.done} of ${trip.total}",
            style = MaterialTheme.typography.bodySmall,
        )
        trip.checklist.items.forEach { check ->
            Text(checkLine(check), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun LazyListScope.section(title: String) {
    item {
        Column {
            HorizontalDivider()
            Text(title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
        }
    }
}

private fun checkLine(check: ItemResult): String {
    val state = when (check.state) {
        ItemResult.State.DONE -> "✓"
        ItemResult.State.MISSING -> "MISSING"
        ItemResult.State.UNKNOWN -> "?"
        ItemResult.State.NOT_NEEDED -> "not needed"
        ItemResult.State.HANDLED -> "handled"
    }
    val label = check.item?.label ?: check.detail
    val detail = when {
        check.item == null -> ""
        check.evidence.isNotEmpty() -> check.evidence.joinToString("; ") { it.oneLine() }
        else -> check.detail
    }
    return listOf(state, label, detail).filter { it.isNotBlank() }.joinToString(" · ")
}

private fun inboxLine(entry: InboxItem): String = when (entry) {
    is InboxItem.File -> entry.reservation.oneLine() + " → " +
        (entry.proposed?.name?.let { if (entry.proposedIsSuggested) "$it (suggested)" else it } ?: "no trip yet")
    is InboxItem.Change -> "Change? ${entry.older.oneLine()} → ${entry.newer.oneLine()}"
}

private fun scanStatus(scan: WorkInfo?): String = when (scan?.state) {
    null -> "Not scanned yet"
    WorkInfo.State.ENQUEUED -> "Waiting for network…"
    WorkInfo.State.RUNNING -> {
        val fetched = scan.progress.getInt(ScanWorker.KEY_FETCHED, 0)
        val total = scan.progress.getInt(ScanWorker.KEY_TOTAL, 0)
        if (total > 0) "Scanning… $fetched of $total" else "Scanning…"
    }
    WorkInfo.State.SUCCEEDED -> "Last scan read ${scan.outputData.getInt(ScanWorker.KEY_FOUND, 0)} booking emails"
    WorkInfo.State.FAILED -> scan.outputData.getString(ScanWorker.KEY_ERROR) ?: "Scan failed"
    WorkInfo.State.BLOCKED, WorkInfo.State.CANCELLED -> "Scan stopped"
}
