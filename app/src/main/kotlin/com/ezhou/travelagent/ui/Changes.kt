package com.ezhou.travelagent.ui

import ledger.Actions
import ledger.ChecklistItem
import ledger.EditableField
import ledger.Filing
import ledger.InboxItem
import ledger.Ledger
import ledger.Mark
import ledger.Trip
import ledger.TripView

// The changes more than one screen makes, each with the way to take it back.

/** [name] is null to leave the app-given name, which follows the bookings until you choose one. */
fun Act.keep(view: TripView, name: String?, nav: Nav) {
    undoable(
        "${name ?: view.title} kept",
        undo = { now, before ->
            Actions.refile(Actions.restoreTrip(now, before, view.trip.id), before, view.members.map { it.reservationId })
        },
    ) { Actions.acceptSuggestion(it, view.suggestion(), name) }
    nav.kept(view.key, view.trip.id)
}

fun Act.notATrip(view: TripView) {
    val ids = view.members.map { it.reservationId }
    undoable("${view.title} is not a trip", undo = { now, before -> Actions.refile(now, before, ids) }) {
        Actions.dismissSuggestion(it, ids)
    }
}

fun Act.skipDraft(view: TripView) {
    val trip = view.trip
    undoable(
        "${view.title} skipped",
        undo = { now, before ->
            val key = trip.holiday
            val restored = Actions.restoreTrip(now, before, trip.id)
            if (key == null || key in before.skippedHolidays) restored else Actions.restoreHoliday(restored, key)
        },
    ) { Actions.skipDraft(it, trip) }
}

fun Act.deleteTrip(view: TripView) {
    val id = view.trip.id
    undoable(
        "${view.title} deleted",
        undo = { now, before ->
            val filed = before.reservations.filter { it.tripId == id }.map { it.reservationId }
            Actions.refile(Actions.restoreTrip(now, before, id), before, filed)
        },
    ) { Actions.deleteTrip(it, id) }
}

fun Act.addTo(trip: Trip, title: String, ids: List<String>) = undoable(
    if (ids.size == 1) "Added to $title" else "${ids.size} added to $title",
    undo = { now, before -> Actions.refile(Actions.restoreTrip(now, before, trip.id), before, ids) },
) { Actions.addTo(it, trip, ids) }

fun Act.moveTo(trip: TripView, id: String) = refiling(id, "Moved to ${trip.title}") { Actions.file(it, id, trip.trip.id) }

fun Act.takeOff(title: String, id: String) = refiling(id, "Taken off $title") { Actions.unfile(it, id) }

fun Act.notMine(name: String, id: String) = refiling(id, "$name hidden as not mine") { Actions.notMine(it, id) }

fun Act.useNewer(change: InboxItem.Change) {
    val older = change.older.reservationId
    val newer = change.newer.reservationId
    undoable("Older booking replaced", undo = { now, before -> Actions.refile(now, before, listOf(older, newer)) }) {
        Actions.replace(it, older, newer)
    }
}

fun Act.keepBoth(change: InboxItem.Change) {
    val older = change.older.reservationId
    val newer = change.newer.reservationId
    undoable("Both bookings kept", undo = { now, _ -> Actions.unkeepApart(now, older, newer) }) {
        Actions.keepApart(it, older, newer)
    }
}

fun Act.dismissMail(key: String) =
    undoable("Mail dismissed", undo = { now, _ -> Actions.restoreDismissed(now, key) }) { Actions.dismissUnread(it, key) }

fun Act.ignoreSender(domain: String) =
    undoable("$domain ignored", undo = { now, _ -> Actions.unignoreSender(now, domain) }) { Actions.ignoreSender(it, domain) }

fun Act.removeItem(tripId: String, itemId: String, label: String) = undoable(
    "$label removed",
    undo = { now, before ->
        val items = before.trips.find { it.id == tripId }?.customItems.orEmpty()
        now.copy(trips = now.trips.map { trip ->
            val present = trip.customItems.associateBy { it.id }
            if (trip.id != tripId) trip
            // In their old order, with whatever was ticked or added since.
            else trip.copy(customItems = items.map { present[it.id] ?: it } + trip.customItems.filter { new -> items.none { it.id == new.id } })
        })
    },
) { Actions.removeCustomItem(it, tripId, itemId) }

private fun Act.refiling(id: String, done: String, transform: (Ledger) -> Ledger) =
    undoable(done, undo = { now, before -> Actions.refile(now, before, listOf(id)) }, transform)

fun Act.mark(tripId: String, item: ChecklistItem, mark: Mark?) = undoable(
    if (mark == null) "Mark removed" else if (mark.kind == Mark.Kind.NOT_NEEDED) "Marked not needed" else "Marked handled",
    undo = { now, before -> Actions.mark(now, tripId, item, before.trips.find { it.id == tripId }?.marks?.get(item)) },
) { Actions.mark(it, tripId, item, mark) }

/** [value] is null to go back to what the mail said. */
fun Act.edit(done: String, id: String, field: EditableField, value: String?) = undoable(
    done,
    undo = { now, before -> Actions.edit(now, id, field, before.reservations.find { it.reservationId == id }?.edits?.get(field)) },
) { Actions.edit(it, id, field, value) }

fun Act.resetEdits(id: String) = undoable(
    "Edits reset",
    undo = { now, before ->
        before.reservations.find { it.reservationId == id }?.edits.orEmpty().entries
            .fold(now) { ledger, (field, value) -> Actions.edit(ledger, id, field, value) }
    },
) { Actions.resetEdits(it, id) }

/** Dining and events sit on whichever trip's dates hold them; there is no filing to change. */
val Filing.isSortable: Boolean get() = this == Filing.FILED || this == Filing.INBOX
