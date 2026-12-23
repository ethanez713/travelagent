package com.ezhou.travelagent.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import com.ezhou.travelagent.LedgerRepository
import com.ezhou.travelagent.R
import com.ezhou.travelagent.ScanWorker
import com.ezhou.travelagent.TripExport
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ledger.Actions
import ledger.Holiday
import ledger.HolidayDrafts
import ledger.PlaceAlias
import ledger.PlaceDirectory
import ledger.Region
import ledger.ScanNews
import ledger.Settings
import ledger.describe

@Composable
fun SettingsScreen(
    settings: Settings,
    today: LocalDate,
    email: String,
    scan: WorkInfo?,
    lastScan: ScanNews?,
    act: Act,
    onReconnect: () -> Unit,
    hiddenCount: Int,
    onHidden: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var exporting by remember { mutableStateOf(false) }
    var exportResult by remember { mutableStateOf<String?>(null) }
    var exportFailed by remember { mutableStateOf(false) }
    var home by remember(settings.homePlaces) { mutableStateOf(settings.homePlaces.joinToString(", ")) }
    // Which row is being edited, or NEW.
    var editing by remember { mutableStateOf<Int?>(null) }
    var editingAlias by remember { mutableStateOf<Int?>(null) }
    var editingHoliday by remember { mutableStateOf<Int?>(null) }

    Column(Modifier.fillMaxSize()) {
        TopBar("Settings", onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = Space.gutter, end = Space.gutter, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(Space.sibling),
        ) {
            Eyebrow("Home")
            PaperCard {
                Column(verticalArrangement = Arrangement.spacedBy(Space.sibling)) {
                    Field("Airport codes or cities", home, { home = it }, placeholder = "ORD, MDW, MKE, Chicago")
                    AppButton(
                        "Save home",
                        Modifier.fillMaxWidth(),
                        enabled = splitPlaces(home) != settings.homePlaces,
                    ) { act { Actions.setHome(it, splitPlaces(home)) } }
                }
            }

            Eyebrow("Regions", settings.regions.size)
            PaperCard {
                Text(
                    "Places you move between without booking anything.",
                    style = Ink.type.bodySmall,
                    color = Ink.colors.muted,
                )
                settings.regions.forEachIndexed { index, region ->
                    ListRow(
                        title = region.name,
                        meta = region.places.joinToString(", "),
                        trailing = { Chevron() },
                        onClick = { editing = index },
                    )
                }
                ListRow(
                    title = "Add region",
                    leading = { Glyph(R.drawable.ic_plus, Ink.colors.textAccent) },
                    titleColor = Ink.colors.textAccent,
                    onClick = { editing = NEW },
                )
            }

            Eyebrow("Other names for places", settings.placeAliases.size)
            PaperCard {
                Text(
                    "A city's other spellings. ${PlaceDirectory.cityAliases.size} are built in.",
                    style = Ink.type.bodySmall,
                    color = Ink.colors.muted,
                )
                settings.placeAliases.forEachIndexed { index, alias ->
                    ListRow(
                        title = "${alias.name} → ${alias.city}",
                        trailing = { Chevron() },
                        onClick = { editingAlias = index },
                    )
                }
                ListRow(
                    title = "Add a name",
                    leading = { Glyph(R.drawable.ic_plus, Ink.colors.textAccent) },
                    titleColor = Ink.colors.textAccent,
                    onClick = { editingAlias = NEW },
                )
            }

            Eyebrow("Holidays", settings.holidays.size)
            PaperCard {
                Text(
                    "Each one that's on shows as a draft trip, Saturday to Sunday around it.",
                    style = Ink.type.bodySmall,
                    color = Ink.colors.muted,
                )
                settings.holidays.forEachIndexed { index, holiday ->
                    ListRow(
                        title = holiday.name,
                        meta = holiday.listMeta(today),
                        trailing = {
                            Toggle(
                                checked = holiday.on,
                                onChange = { on ->
                                    act { ledger ->
                                        Actions.setHolidays(
                                            ledger,
                                            ledger.settings.holidays.map { item ->
                                                if (item.id == holiday.id) item.copy(on = on) else item
                                            },
                                        )
                                    }
                                },
                                label = holiday.name,
                            )
                        },
                        onClick = { editingHoliday = index },
                    )
                }
                ListRow(
                    title = "Add holiday",
                    leading = { Glyph(R.drawable.ic_plus, Ink.colors.textAccent) },
                    titleColor = Ink.colors.textAccent,
                    onClick = { editingHoliday = NEW },
                )
            }

            Eyebrow("Gmail")
            PaperCard {
                Column(verticalArrangement = Arrangement.spacedBy(Space.sibling)) {
                    Value(email, Ink.colors.body)
                    Text(
                        scanStatus(scan, lastScan),
                        style = Ink.type.bodySmall,
                        color = if (scan?.state == WorkInfo.State.FAILED) Ink.colors.textDanger else Ink.colors.muted,
                    )
                    AppButton("Scan now", Modifier.fillMaxWidth(), enabled = !scan.isRunning) { ScanWorker.start(context) }
                    AppButton("Reconnect Google", Modifier.fillMaxWidth(), onClick = onReconnect)
                }
            }

            Eyebrow("Sheet")
            PaperCard {
                Column(verticalArrangement = Arrangement.spacedBy(Space.sibling)) {
                    AppButton(
                        if (exporting) "Exporting…" else "Export to Sheet",
                        Modifier.fillMaxWidth(),
                        enabled = !exporting,
                    ) {
                        if (!exporting) {
                            exporting = true
                            exportResult = null
                            // Not this screen's scope: leaving Settings must not cut an export in half.
                            LedgerRepository.get(context).scope.launch {
                                try {
                                    TripExport.run(context)
                                    exportFailed = false
                                    exportResult = "Exported"
                                } catch (failure: CancellationException) {
                                    throw failure
                                } catch (failure: Exception) {
                                    exportFailed = true
                                    exportResult = failure.message?.lineSequence()?.firstOrNull { it.isNotBlank() }?.take(180)
                                        ?: "Export failed"
                                } finally {
                                    exporting = false
                                }
                            }
                        }
                    }
                    settings.exportSheetId?.let { id ->
                        AppButton("Open sheet", Modifier.fillMaxWidth()) {
                            openLink(context, "https://docs.google.com/spreadsheets/d/$id")
                        }
                    }
                    exportResult?.let { text ->
                        Text(
                            text,
                            style = Ink.type.bodySmall,
                            color = if (exportFailed) Ink.colors.textDanger else Ink.colors.muted,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Eyebrow("Hidden")
            PaperCard {
                ListRow(
                    title = "Not mine, senders and mail",
                    trailing = {
                        Value(hiddenCount.toString())
                        Chevron()
                    },
                    onClick = onHidden,
                )
            }
        }
    }

    editing?.let { index ->
        RegionSheet(
            existing = settings.regions.getOrNull(index),
            onSave = { region ->
                act { Actions.setRegions(it, it.settings.regions.with(index, region)) }
            },
            onRemove = { act { Actions.setRegions(it, it.settings.regions.without(index)) } },
        ) { editing = null }
    }

    editingAlias?.let { index ->
        AliasSheet(
            existing = settings.placeAliases.getOrNull(index),
            onSave = { alias ->
                act { Actions.setPlaceAliases(it, it.settings.placeAliases.with(index, alias)) }
            },
            onRemove = { act { Actions.setPlaceAliases(it, it.settings.placeAliases.without(index)) } },
        ) { editingAlias = null }
    }

    editingHoliday?.let { index ->
        HolidaySheet(
            existing = settings.holidays.getOrNull(index),
            today = today,
            onSave = { holiday ->
                act { Actions.setHolidays(it, it.settings.holidays.with(index, holiday)) }
            },
            onRemove = { act { Actions.setHolidays(it, it.settings.holidays.without(index)) } },
        ) { editingHoliday = null }
    }
}

@Composable
private fun RegionSheet(existing: Region?, onSave: (Region) -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var places by remember { mutableStateOf(existing?.places?.joinToString(", ").orEmpty()) }
    Sheet(if (existing == null) "Add region" else "Edit region", onDismiss) {
        Field("Name", name, { name = it }, placeholder = "Pacific Northwest")
        Field("Airport codes or cities", places, { places = it }, placeholder = "SEA, PDX, PAE")
        AppButton(
            "Save",
            Modifier.fillMaxWidth(),
            ButtonKind.PRIMARY,
            enabled = name.isNotBlank() && splitPlaces(places).isNotEmpty(),
        ) {
            onSave(Region(name.trim(), splitPlaces(places)))
            onDismiss()
        }
        if (existing != null) {
            AppButton("Remove region", Modifier.fillMaxWidth()) {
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
    Sheet(if (existing == null) "Add a name" else "Edit name", onDismiss) {
        Field("Name as written", name, { name = it }, placeholder = "Lisboa Oriente")
        Field("City it is", city, { city = it }, placeholder = "Lisbon")
        AppButton(
            "Save",
            Modifier.fillMaxWidth(),
            ButtonKind.PRIMARY,
            enabled = name.isNotBlank() && city.isNotBlank(),
        ) {
            onSave(PlaceAlias(name.trim(), city.trim()))
            onDismiss()
        }
        if (existing != null) {
            AppButton("Remove", Modifier.fillMaxWidth()) {
                onRemove()
                onDismiss()
            }
        }
    }
}

private fun Holiday.listMeta(today: LocalDate): String {
    val next = HolidayDrafts.next(this, today)?.date?.spoken()
    return if (next == null) date.describe() else "$next · ${date.describe()}"
}

private const val NEW = -1

private fun <T> List<T>.with(index: Int, item: T): List<T> =
    if (index == NEW) this + item else mapIndexed { i, old -> if (i == index) item else old }

private fun <T> List<T>.without(index: Int): List<T> = filterIndexed { i, _ -> i != index }
