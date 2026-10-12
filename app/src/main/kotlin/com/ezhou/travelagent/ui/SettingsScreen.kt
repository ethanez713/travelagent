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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import com.ezhou.travelagent.R
import com.ezhou.travelagent.ScanWorker
import com.ezhou.travelagent.TripExport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ledger.Actions
import ledger.PlaceAlias
import ledger.PlaceDirectory
import ledger.Region
import ledger.ScanNews
import ledger.Settings

@Composable
fun SettingsScreen(
    settings: Settings,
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
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    var exportResult by remember { mutableStateOf<String?>(null) }
    var exportFailed by remember { mutableStateOf(false) }
    var home by remember(settings.homePlaces) { mutableStateOf(settings.homePlaces.joinToString(", ")) }
    // -1 is a row not yet in the list.
    var editing by remember { mutableStateOf<Int?>(null) }
    var editingAlias by remember { mutableStateOf<Int?>(null) }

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
                    onClick = { editing = NEW_REGION },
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
                    onClick = { editingAlias = NEW_ALIAS },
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
                            scope.launch {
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
                val next = if (index == NEW_REGION) settings.regions + region
                else settings.regions.mapIndexed { i, old -> if (i == index) region else old }
                act { Actions.setRegions(it, next) }
            },
            onRemove = { act { Actions.setRegions(it, settings.regions.filterIndexed { i, _ -> i != index }) } },
        ) { editing = null }
    }

    editingAlias?.let { index ->
        AliasSheet(
            existing = settings.placeAliases.getOrNull(index),
            onSave = { alias ->
                val next = if (index == NEW_ALIAS) settings.placeAliases + alias
                else settings.placeAliases.mapIndexed { i, old -> if (i == index) alias else old }
                act { Actions.setPlaceAliases(it, next) }
            },
            onRemove = { act { Actions.setPlaceAliases(it, settings.placeAliases.filterIndexed { i, _ -> i != index }) } },
        ) { editingAlias = null }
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

private const val NEW_REGION = -1
private const val NEW_ALIAS = -1
