package com.ezhou.travelagent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.ezhou.travelagent.R
import com.ezhou.travelagent.ScanState
import java.time.LocalDate
import ledger.Actions
import ledger.Holiday
import ledger.HolidayDate
import ledger.HolidayDrafts
import ledger.Ledger
import ledger.PlaceAlias
import ledger.PlaceDirectory
import ledger.Region
import ledger.ScanNews
import ledger.dayText
import ledger.describe

@Composable
fun SettingsScreen(ledger: Ledger, phone: Phone, act: Act, nav: Nav) {
    val settings = ledger.settings
    val today = Today
    // Which row is being edited, or NEW.
    var editingRegion by remember { mutableStateOf<Int?>(null) }
    var editingAlias by remember { mutableStateOf<Int?>(null) }
    var editingHoliday by remember { mutableStateOf<Int?>(null) }

    Column(Modifier.fillMaxSize()) {
        TopBar("Settings")
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Group("Gmail", "read only") { GmailRows(phone, ledger.lastScan) }
            Group("Home", places(settings.homePlaces.size)) { HomeChips(settings.homePlaces, act, nav) }
            Group("Regions", "no booking needed inside one") {
                settings.regions.forEachIndexed { index, region ->
                    GroupRow(region.name, region.places.joinToString(", "), index > 0, { editingRegion = index }) { Chevron() }
                }
                AddRow("Add region", side = 12.dp) { editingRegion = NEW }
            }
            Group("Other names for places", "${PlaceDirectory.cityAliases.size} built in") {
                settings.placeAliases.forEachIndexed { index, alias ->
                    GroupRow("${alias.name} → ${alias.city}", null, index > 0, { editingAlias = index }) { Chevron() }
                }
                AddRow("Add a name", side = 12.dp) { editingAlias = NEW }
            }
            Group("Holidays", "shown as draft trips") {
                settings.holidays.forEachIndexed { index, holiday ->
                    GroupRow(holiday.name, holiday.detail(today), index > 0, { editingHoliday = index }) {
                        Toggle(holiday.on, holiday.name) { on -> act { it.withHoliday(holiday.id) { item -> item.copy(on = on) } } }
                    }
                }
                AddRow("Add holiday", side = 12.dp) { editingHoliday = NEW }
            }
            Group("Google Sheet", null) { SheetRows(settings.exportSheetId, phone) }
            val cities = PlaceNames
            val hidden = HiddenList.entries.associateWith { hiddenRows(it, ledger, today, cities).size }
            Group("Hidden", hidden.values.sum().toString()) {
                HiddenList.entries.forEachIndexed { index, list ->
                    val count = hidden.getValue(list)
                    GroupRow(list.label, null, index > 0, { nav.hidden(list) }) {
                        Meta(count.toString())
                        Chevron()
                    }
                }
            }
        }
    }

    editingRegion?.let { index ->
        RegionSheet(
            existing = settings.regions.getOrNull(index),
            onSave = { region -> act { Actions.setRegions(it, it.settings.regions.with(index, region)) } },
            onRemove = { act { Actions.setRegions(it, it.settings.regions.without(index)) } },
        ) { editingRegion = null }
    }
    editingAlias?.let { index ->
        AliasSheet(
            existing = settings.placeAliases.getOrNull(index),
            onSave = { alias -> act { Actions.setPlaceAliases(it, it.settings.placeAliases.with(index, alias)) } },
            onRemove = { act { Actions.setPlaceAliases(it, it.settings.placeAliases.without(index)) } },
        ) { editingAlias = null }
    }
    editingHoliday?.let { index ->
        HolidaySheet(
            existing = settings.holidays.getOrNull(index),
            today = today,
            onSave = { holiday -> act { Actions.setHolidays(it, it.settings.holidays.with(index, holiday)) } },
            onRemove = { act { Actions.setHolidays(it, it.settings.holidays.without(index)) } },
        ) { editingHoliday = null }
    }
}

@Composable
private fun Group(title: String, fact: String?, content: @Composable ColumnScope.() -> Unit) {
    Section(title, fact, side = 16.dp)
    Card(Modifier.padding(horizontal = 12.dp), content)
}

@Composable
private fun GroupRow(title: String, detail: String?, rule: Boolean, onClick: (() -> Unit)?, trailing: @Composable () -> Unit) =
    ListRow(title, meta = detail, side = 12.dp, rule = rule, metaLines = 2, onClick = onClick) { trailing() }

@Composable
private fun GmailRows(phone: Phone, lastScan: ScanNews?) {
    val today = Today
    val account = phone.account
    val connected = account is Account.Connected
    ListRow(
        if (account is Account.Connected) account.email else "Gmail not connected",
        meta = scanStatus(phone.scan, lastScan, today),
        side = 12.dp, rule = false, metaLines = 3,
    ) { AppButton("Scan now", kind = ButtonKind.PRIMARY, enabled = connected && !phone.scan.isRunning, onClick = phone.onScan) }
    val access = when (account) {
        Account.Loading -> "checking"
        is Account.None -> account.problem ?: "not granted"
        is Account.Unreadable -> account.message
        is Account.Connected ->
            if ((phone.scan as? ScanState.Failed)?.why == ScanState.Reason.ACCESS_EXPIRED) "expired" else "granted"
    }
    ListRow("Google access", meta = access, side = 12.dp, metaLines = 3) {
        AppButton(if (connected) "Reconnect" else "Connect", onClick = phone.onConnect)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeChips(places: List<String>, act: Act, nav: Nav) {
    FlowRow(
        Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        places.forEach { place ->
            Box(
                Modifier.clip(RoundedCornerShape(Radius.control))
                    .clickable(onClickLabel = "Remove", role = Role.Button) {
                        act.undoable("$place removed from home", undo = { now, before -> Actions.setHome(now, before.settings.homePlaces) }) {
                            Actions.setHome(it, it.settings.homePlaces - place)
                        }
                    }
                    .heightIn(min = Space.touch),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    Modifier.clip(RoundedCornerShape(Radius.control)).background(Colors.control).heightIn(min = 32.dp)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Line(place, Type.button)
                    Glyph(R.drawable.ic_x, Colors.faint, 12.dp)
                }
            }
        }
        TextAction("+ Add", "Add home") { nav.open(AppSheet.AddHome) }
    }
}

@Composable
private fun SheetRows(sheetId: String?, phone: Phone) {
    val export = phone.export
    Column(Modifier.padding(horizontal = 10.dp, vertical = 5.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(
                if (export == Export.Running) "Exporting" else "Export now",
                Modifier.weight(1f), ButtonKind.PRIMARY, enabled = export != Export.Running, onClick = phone.onExport,
            )
            if (sheetId != null) {
                AppButton("Open sheet", Modifier.weight(1f)) { phone.openLink("https://docs.google.com/spreadsheets/d/$sheetId") }
            }
        }
        when (export) {
            Export.Done -> Meta("exported", color = Colors.ok)
            is Export.Failed -> Meta(export.message, color = Colors.gap, maxLines = 3)
            Export.Idle, Export.Running -> Unit
        }
    }
}

private fun places(count: Int): String = when (count) {
    0 -> "not set"
    1 -> "1 place"
    else -> "$count places"
}

private fun Ledger.withHoliday(id: String, change: (Holiday) -> Holiday): Ledger =
    Actions.setHolidays(this, settings.holidays.map { if (it.id == id) change(it) else it })

@Composable
private fun RegionSheet(existing: Region?, onSave: (Region) -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var places by remember { mutableStateOf(existing?.places?.joinToString(", ").orEmpty()) }
    Sheet(if (existing == null) "Add region" else "Edit region", onDismiss, footer = {
        SheetButtons("Save", name.isNotBlank() && splitPlaces(places).isNotEmpty(), onDismiss) {
            onSave(Region(name.trim(), splitPlaces(places)))
            onDismiss()
        }
    }) {
        Field("Name", name, { name = it }, placeholder = "Pacific Northwest", capitals = KeyboardCapitalization.Words)
        Field("Airport codes or cities", places, { places = it }, placeholder = "SEA, PDX, PAE", capitals = KeyboardCapitalization.Words)
        if (existing != null) {
            AppButton("Remove region", Modifier.fillMaxWidth(), ButtonKind.DANGER) {
                onRemove()
                onDismiss()
            }
        }
    }
}

@Composable
private fun AliasSheet(existing: PlaceAlias?, onSave: (PlaceAlias) -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var city by remember { mutableStateOf(existing?.city.orEmpty()) }
    Sheet(if (existing == null) "Add a name" else "Edit name", onDismiss, footer = {
        SheetButtons("Save", name.isNotBlank() && city.isNotBlank(), onDismiss) {
            onSave(PlaceAlias(name.trim(), city.trim()))
            onDismiss()
        }
    }) {
        Field("Name as written", name, { name = it }, placeholder = "Lisboa Oriente", capitals = KeyboardCapitalization.Words)
        Field("City it is", city, { city = it }, placeholder = "Lisbon", capitals = KeyboardCapitalization.Words)
        if (existing != null) {
            AppButton("Remove name", Modifier.fillMaxWidth(), ButtonKind.DANGER) {
                onRemove()
                onDismiss()
            }
        }
    }
}

private fun Holiday.detail(today: LocalDate): String =
    listOfNotNull(
        HolidayDrafts.next(this, today)?.date?.dayText(today),
        // A fixed date says its own rule.
        date.takeIf { it !is HolidayDate.Fixed }?.describe(),
    ).joinToString(", ")

private const val NEW = -1

private fun <T> List<T>.with(index: Int, item: T): List<T> =
    if (index == NEW) this + item else mapIndexed { i, old -> if (i == index) item else old }

private fun <T> List<T>.without(index: Int): List<T> = filterIndexed { i, _ -> i != index }
