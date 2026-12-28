package com.ezhou.travelagent.ui

import com.ezhou.travelagent.R
import ledger.ReservationType
import ledger.WallTime

enum class Tab(val label: String, val icon: Int) {
    TRIPS("Trips", R.drawable.ic_luggage),
    CALENDAR("Calendar", R.drawable.ic_calendar_days),
    MAIL("Mail", R.drawable.ic_inbox),
    SETTINGS("Settings", R.drawable.ic_settings),
}

enum class HiddenList(val label: String) {
    NOT_MINE("Not mine"),
    SENDERS("Ignored senders"),
    MAIL("Dismissed mail"),
    HOLIDAYS("Skipped holidays"),
}

/** Everything that opens over a screen. Each names what it is about by id, and closes when that is gone. */
sealed interface AppSheet {
    data object NewTrip : AppSheet
    data object AddHome : AppSheet
    data class TripMenu(val trip: String) : AppSheet
    data class Checklist(val trip: String) : AppSheet
    data class Rename(val trip: String) : AppSheet
    data class EditTrip(val trip: String) : AppSheet
    data class Plan(val trip: String) : AppSheet
    data class KeepNamed(val trip: String) : AppSheet
    data class AddItem(val trip: String) : AppSheet
    data class Pending(val trip: String) : AppSheet
    data class Item(val trip: String, val item: String) : AppSheet

    /** On [trip] when it is known, and settling [mail] when it came from one that could not be read. */
    data class AddBooking(
        val trip: String? = null,
        val mail: String? = null,
        val type: ReservationType = ReservationType.FLIGHT,
        val start: WallTime? = null,
        val end: WallTime? = null,
    ) : AppSheet

    data class ChooseTrip(val booking: String) : AppSheet
    data class Mail(val key: String) : AppSheet
}

class Nav(
    val trip: (String) -> Unit,
    val booking: (String) -> Unit,
    val hidden: (HiddenList) -> Unit,
    val tab: (Tab) -> Unit,
    val back: () -> Unit,
    /** The suggestion shown under one key is stored under another. */
    val kept: (key: String, tripId: String) -> Unit,
    val open: (AppSheet) -> Unit,
    val close: () -> Unit,
)
