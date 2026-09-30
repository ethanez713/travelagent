package com.ezhou.travelagent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ledger.Reservation

private enum class Tab(val label: String) { STATUS("Status"), REVIEW("Review"), RESERVATIONS("Reservations") }

@Composable
fun LedgerScreen(
    email: String,
    snapshot: LedgerSnapshot,
    onChangeLedger: () -> Unit,
) {
    var tab by remember { mutableStateOf(Tab.STATUS) }

    Column(Modifier.fillMaxSize()) {
        Text(email, Modifier.padding(horizontal = 16.dp))
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Tab.entries.forEach { entry ->
                TextButton(onClick = { tab = entry }) {
                    Text(entry.label, fontWeight = if (entry == tab) FontWeight.Bold else FontWeight.Normal)
                }
            }
            TextButton(onClick = onChangeLedger) { Text("Change") }
        }
        HorizontalDivider()
        when (tab) {
            Tab.STATUS -> StatusTab(snapshot)
            Tab.REVIEW -> ReviewTab(snapshot)
            Tab.RESERVATIONS -> ReservationsTab(snapshot)
        }
    }
}

@Composable
private fun StatusTab(snapshot: LedgerSnapshot) {
    val readiness = snapshot.readiness()
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            val q = snapshot.review
            Text(
                "${snapshot.trips.size} trips · ${snapshot.reservations.size} reservations · " +
                    "${snapshot.unassigned.size} unassigned · ${q.size} to review",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        readiness.forEach { trip ->
            item {
                val dates = listOfNotNull(trip.trip.startDate, trip.trip.endDate).joinToString(" → ").ifEmpty { "no dates" }
                val destinations = snapshot.destinations(trip)
                Column {
                    Text(
                        trip.trip.name + (if (trip.trip.suggested) " (suggested)" else "") +
                            if (destinations.isEmpty()) "" else "  —  ${destinations.joinToString(", ")}",
                        fontWeight = FontWeight.Bold,
                    )
                    Text("$dates · ${trip.attached.size} reservation(s)", style = MaterialTheme.typography.bodySmall)
                    trip.checks.forEach { check ->
                        Text(
                            "${check.requirement.wire.replace('_', ' ')} — " +
                                "${check.state.wire.uppercase()} — ${check.note}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewTab(snapshot: LedgerSnapshot) {
    val q = snapshot.review
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        bucket("Accept in bulk", q.confident)
        bucket("Worth opening", q.needsCheck)
        bucket("Read as nothing", q.unreadable)
        if (q.merges.isNotEmpty()) item { Text("Merge candidates: ${q.merges.size}", fontWeight = FontWeight.Bold) }
        if (q.ruleCandidates.isNotEmpty()) {
            item {
                Column {
                    Text("Write a rule for:", fontWeight = FontWeight.Bold)
                    q.ruleCandidates.take(10).forEach {
                        Text(
                            "${it.total}  ${it.providerId} (${it.unreadable} unread, ${it.partial} partial)",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
        if (q.size == 0) item { Text("Nothing awaiting review.") }
    }
}

@Composable
private fun ReservationsTab(snapshot: LedgerSnapshot) {
    val rows = snapshot.reservations.sortedWith(compareBy(nullsLast()) { it.start?.date })
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { r ->
            item {
                Column {
                    Text(describe(r))
                    Text(
                        listOfNotNull(
                            r.type.wire,
                            r.tripName ?: "unassigned",
                            r.triageState.name.lowercase(),
                            r.parsed.parseConfidence.name.lowercase(),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.bucket(heading: String, rows: List<Reservation>) {
    if (rows.isEmpty()) return
    item {
        Column {
            Text("$heading  ${rows.size}", fontWeight = FontWeight.Bold)
            rows.take(30).forEach { Text(describe(it), style = MaterialTheme.typography.bodySmall) }
            if (rows.size > 30) Text("… and ${rows.size - 30} more", style = MaterialTheme.typography.bodySmall)
        }
    }
}
