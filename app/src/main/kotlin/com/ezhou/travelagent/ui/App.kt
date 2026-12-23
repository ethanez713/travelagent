package com.ezhou.travelagent.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkManager
import com.ezhou.travelagent.LedgerRepository
import com.ezhou.travelagent.ScanWorker
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.launch
import ledger.Dashboard
import ledger.Filing
import ledger.HolidayDrafts
import ledger.Ledger
import ledger.PlaceDirectory
import ledger.UnreadMail

private sealed interface Screen {
    data object Home : Screen
    data class Trip(val key: String) : Screen
    data class Booking(val id: String) : Screen
    data object Unread : Screen
    data object Settings : Screen
    data object Hidden : Screen
}

@Composable
fun App(email: String, repository: LedgerRepository, onReconnect: () -> Unit) {
    val context = LocalContext.current
    val ledger by repository.state.collectAsStateWithLifecycle()
    var today by remember { mutableStateOf(LocalDate.now()) }
    // The app can sit open past midnight without anything else asking for a redraw.
    LifecycleResumeEffect(Unit) {
        today = LocalDate.now()
        onPauseOrDispose { }
    }
    val dashboard = remember(ledger, today) { Dashboard.of(ledger, today, PlaceDirectory.airports) }
    val scans by remember { WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(ScanWorker.NAME) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val scan = scans.lastOrNull()

    val stack = remember { mutableStateListOf<Screen>(Screen.Home) }
    // Held here because Home leaves composition while a trip is open.
    var homeMode by remember { mutableStateOf(HOME_LIST) }
    var pastOpen by remember { mutableStateOf(false) }
    val back: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    val act: Act = { transform -> 
        repository.scope.launch {
            try {
                repository.update(transform)
            } catch (failure: IOException) {
                Toast.makeText(context, "Not saved: ${failure.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
    BackHandler(enabled = stack.size > 1, onBack = back)

    Box(Modifier.fillMaxSize().background(Ink.colors.bgApp).safeDrawingPadding()) {
        when (val screen = stack.last()) {
            Screen.Home -> HomeScreen(
                dashboard = dashboard,
                homeUnset = ledger.settings.homePlaces.isEmpty(),
                scan = scan,
                lastScan = ledger.lastScan,
                today = today,
                mode = homeMode,
                onMode = { homeMode = it },
                pastOpen = pastOpen,
                onPastOpen = { pastOpen = it },
                act = act,
                onTrip = { stack += Screen.Trip(it) },
                onBooking = { stack += Screen.Booking(it) },
                onUnread = { stack += Screen.Unread },
                onSettings = { stack += Screen.Settings },
            )
            is Screen.Trip -> {
                val view = dashboard.trip(screen.key)
                if (view == null) Close(back)
                else TripScreen(
                    view = view,
                    act = act,
                    onBack = back,
                    onBooking = { stack += Screen.Booking(it) },
                    onKept = { stack[stack.lastIndex] = Screen.Trip(it) },
                )
            }
            is Screen.Booking -> {
                val reservation = ledger.reservations.firstOrNull { it.reservationId == screen.id }
                if (reservation == null) Close(back)
                else BookingScreen(
                    reservation = reservation,
                    replacement = ledger.reservations.firstOrNull { it.reservationId == reservation.supersededBy },
                    trips = (dashboard.upcoming + dashboard.past).filter { !it.suggested && !it.draft },
                    act = act,
                    onBack = back,
                )
            }
            Screen.Unread -> UnreadScreen(
                unread = dashboard.unread,
                trips = dashboard.upcoming.filter { !it.suggested && !it.draft },
                act = act,
                onBack = back,
            )
            Screen.Settings -> SettingsScreen(
                settings = ledger.settings,
                today = today,
                email = email,
                scan = scan,
                lastScan = ledger.lastScan,
                act = act,
                onReconnect = onReconnect,
                hiddenCount = hiddenCount(ledger, today),
                onHidden = { stack += Screen.Hidden },
                onBack = back,
            )
            Screen.Hidden -> HiddenScreen(ledger = ledger, today = today, act = act, onBack = back)
        }
    }
}

/** Closes what is showing something that has gone, after the frame rather than while drawing it. */
@Composable
internal fun Close(close: () -> Unit) = LaunchedEffect(Unit) { close() }

private fun hiddenCount(ledger: Ledger, today: LocalDate): Int =
    ledger.reservations.count { it.filing == Filing.NOT_MINE } +
        ledger.ignoredSenders.size +
        ledger.unread.count { it.state == UnreadMail.State.DISMISSED } +
        HolidayDrafts.skipped(ledger.settings.holidays, ledger.skippedHolidays, today).size
