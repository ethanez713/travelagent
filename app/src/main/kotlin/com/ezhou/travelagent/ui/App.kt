package com.ezhou.travelagent.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ezhou.travelagent.LedgerRepository
import java.time.LocalDate
import ledger.Cities
import ledger.Dashboard
import ledger.PlaceDirectory

private sealed interface Screen {
    data class Root(val tab: Tab) : Screen
    data class Trip(val key: String) : Screen
    data class Booking(val id: String) : Screen
    data class Hidden(val list: HiddenList) : Screen
}

@Composable
fun App(repository: LedgerRepository, phone: Phone, notices: SnackbarHostState, onDarkTop: (Boolean) -> Unit) {
    val ledger by repository.state.collectAsStateWithLifecycle()
    var today by remember { mutableStateOf(LocalDate.now()) }
    // The app can sit open past midnight without anything else asking for a redraw.
    LifecycleResumeEffect(Unit) {
        today = LocalDate.now()
        onPauseOrDispose { }
    }
    val dashboard = remember(ledger, today) { Dashboard.of(ledger, today, PlaceDirectory.airports) }
    val cities = remember(ledger.settings) { Cities.of(ledger.settings, PlaceDirectory.airports) }
    val act = remember(repository, notices) { Act(repository, notices) }

    var tab by remember { mutableStateOf(Tab.TRIPS) }
    val stacks = remember { Tab.entries.associateWith { mutableStateListOf<Screen>(Screen.Root(it)) } }
    var sheet by remember { mutableStateOf<AppSheet?>(null) }
    val kept = rememberSaveableStateHolder()
    val stack = stacks.getValue(tab)

    fun placeOf(depth: Int) = "$tab/$depth/${stack[depth]}"
    fun pop() {
        kept.removeState(placeOf(stack.lastIndex))
        stack.removeAt(stack.lastIndex)
    }
    val nav = remember {
        Nav(
            trip = { key -> stacks.getValue(tab) += Screen.Trip(key) },
            booking = { id -> stacks.getValue(tab) += Screen.Booking(id) },
            hidden = { list -> stacks.getValue(tab) += Screen.Hidden(list) },
            tab = { tab = it },
            back = {
                val current = stacks.getValue(tab)
                if (current.size > 1) {
                    kept.removeState("$tab/${current.lastIndex}/${current.last()}")
                    current.removeAt(current.lastIndex)
                }
            },
            kept = { key, id ->
                stacks.values.forEach { screens ->
                    screens.indices.filter { screens[it] == Screen.Trip(key) }.forEach { screens[it] = Screen.Trip(id) }
                }
            },
            open = { sheet = it },
            close = { sheet = null },
        )
    }
    BackHandler(enabled = stack.size > 1 || tab != Tab.TRIPS) { if (stack.size > 1) pop() else tab = Tab.TRIPS }

    val shown = stack.last()
    val onTripHead = shown is Screen.Trip
    LaunchedEffect(onTripHead) { onDarkTop(onTripHead) }

    CompositionLocalProvider(LocalToday provides today, LocalCities provides cities) {
        Column(Modifier.fillMaxSize().background(Colors.background)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                kept.SaveableStateProvider(placeOf(stack.lastIndex)) {
                    ScreenContent(shown, dashboard, ledger, phone, act, nav)
                }
                SnackbarHost(notices, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) { Notice(it) }
            }
            TabBar(tab, dashboard.answersWanted) { chosen ->
                if (chosen == tab) while (stack.size > 1) pop() else tab = chosen
            }
        }
        sheet?.let { OpenSheet(it, dashboard, ledger, phone, act, nav) }
    }
}

@Composable
private fun ScreenContent(screen: Screen, dashboard: Dashboard, ledger: ledger.Ledger, phone: Phone, act: Act, nav: Nav) {
    val sides = WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal)
    val inset = Modifier.fillMaxSize().windowInsetsPadding(sides)
    when (screen) {
        is Screen.Root -> Box(inset) {
            when (screen.tab) {
                Tab.TRIPS -> TripsScreen(dashboard, ledger.settings.homePlaces.isEmpty(), ledger.lastScan, phone, act, nav)
                Tab.CALENDAR -> CalendarScreen(dashboard, nav)
                Tab.MAIL -> MailScreen(dashboard, ledger.lastScan, phone, act, nav)
                Tab.SETTINGS -> SettingsScreen(ledger, phone, act, nav)
            }
        }
        is Screen.Trip -> {
            val view = dashboard.trip(screen.key)
            if (view == null) Close(nav.back)
            // The head of a trip fills the width, behind any cutout.
            else TripScreen(view, sides, act, nav)
        }
        is Screen.Booking -> {
            val reservation = ledger.reservations.firstOrNull { it.reservationId == screen.id }
            if (reservation == null) Close(nav.back)
            else Box(inset) { BookingScreen(reservation, ledger, dashboard, phone, act, nav) }
        }
        is Screen.Hidden -> Box(inset) { HiddenScreen(screen.list, ledger, act, nav) }
    }
}

@Composable
private fun TabBar(selected: Tab, waiting: Int, onSelect: (Tab) -> Unit) {
    val sides = WindowInsets.navigationBars.union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
    Row(Modifier.fillMaxWidth().background(Colors.surface).ruleAbove().windowInsetsPadding(sides)) {
        Tab.entries.forEach { tab ->
            val on = tab == selected
            val ink = if (on) Colors.text else Colors.muted
            val badge = if (tab == Tab.MAIL && waiting > 0) waiting else null
            Column(
                Modifier.weight(1f).selectable(on, role = Role.Tab) { onSelect(tab) }
                    .semantics(mergeDescendants = true) {
                        if (badge != null) contentDescription = "${tab.label}, $badge waiting for an answer"
                    }
                    .heightIn(min = 52.dp).padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            ) {
                Box {
                    Glyph(tab.icon, ink, 21.dp)
                    if (badge != null) Badge(badge, Modifier.align(Alignment.TopEnd))
                }
                Line(tab.label, if (on) Type.tinyStrong else Type.tiny, ink)
            }
        }
    }
}

@Composable
private fun Badge(count: Int, modifier: Modifier) {
    Box(
        modifier.offset(x = 12.dp, y = (-5).dp).sizeIn(minWidth = 16.dp, minHeight = 16.dp)
            .background(Colors.badge, CircleShape).padding(horizontal = 4.dp).clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) { Text(if (count > 99) "99+" else count.toString(), color = Colors.onTile, style = Type.tag, maxLines = 1) }
}

@Composable
private fun Notice(data: SnackbarData) {
    Row(
        Modifier.padding(horizontal = Space.side, vertical = 8.dp).fillMaxWidth()
            .clip(RoundedCornerShape(Radius.strip)).background(Colors.primary)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .heightIn(min = 44.dp).padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Line(data.visuals.message, Type.button, Colors.onPrimary, Modifier.weight(1f).padding(vertical = 8.dp), maxLines = 3)
        data.visuals.actionLabel?.let { TextAction(it, color = Colors.onPrimary) { data.performAction() } }
    }
}

/** Closes what is showing something that has gone, after the frame rather than while drawing it. */
@Composable
internal fun Close(close: () -> Unit) = LaunchedEffect(Unit) { close() }
