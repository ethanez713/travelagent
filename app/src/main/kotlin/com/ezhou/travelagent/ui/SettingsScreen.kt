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
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ledger.Actions
import ledger.Holiday
import ledger.HolidayDate
import ledger.HolidayDrafts
import ledger.PlaceAlias
import ledger.PlaceDirectory
import ledger.Region
import ledger.ScanNews
import ledger.Settings
import ledger.WeekendSide
import ledger.describe
import ledger.usRange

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
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    var exportResult by remember { mutableStateOf<String?>(null) }
    var exportFailed by remember { mutableStateOf(false) }
    var home by remember(settings.homePlaces) { mutableStateOf(settings.homePlaces.joinToString(", ")) }
    // -1 is a row not yet in the list.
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
                    onClick = { editingHoliday = NEW_HOLIDAY },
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

    editingHoliday?.let { index ->
        HolidaySheet(
            existing = settings.holidays.getOrNull(index),
            today = today,
            onSave = { holiday ->
                val next = if (index == NEW_HOLIDAY) settings.holidays + holiday
                else settings.holidays.mapIndexed { i, old -> if (i == index) holiday else old }
                act { Actions.setHolidays(it, next) }
            },
            onRemove = { act { Actions.setHolidays(it, settings.holidays.filterIndexed { i, _ -> i != index }) } },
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

@Composable
private fun HolidaySheet(
    existing: Holiday?,
    today: LocalDate,
    onSave: (Holiday) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val initial = existing?.date
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var destination by remember { mutableStateOf(existing?.destination.orEmpty()) }
    var weekendSide by remember { mutableStateOf(existing?.weekendSide ?: WeekendSide.BEFORE) }
    var kind by remember {
        mutableStateOf(
            when (initial) {
                is HolidayDate.NthWeekday -> DateKind.WEEKDAY
                is HolidayDate.Lunar -> DateKind.LUNAR
                else -> DateKind.FIXED
            },
        )
    }
    var month by remember {
        mutableStateOf(
            when (initial) {
                is HolidayDate.Fixed -> initial.month
                is HolidayDate.NthWeekday -> initial.month
                is HolidayDate.Lunar -> initial.month
                null -> 1
            },
        )
    }
    var day by remember {
        mutableStateOf(
            when (initial) {
                is HolidayDate.Fixed -> initial.day
                is HolidayDate.Lunar -> initial.day
                else -> 1
            },
        )
    }
    var nth by remember { mutableStateOf((initial as? HolidayDate.NthWeekday)?.nth ?: 1) }
    var weekday by remember { mutableStateOf((initial as? HolidayDate.NthWeekday)?.weekday ?: DayOfWeek.MONDAY.value) }
    var picking by remember { mutableStateOf<HolidayPick?>(null) }

    val rule = holidayRule(kind, month, day, nth, weekday)
    val draft = Holiday(
        id = existing?.id ?: "preview",
        name = name,
        date = rule,
        weekendSide = weekendSide,
    )
    val upcoming = HolidayDrafts.occurrences(draft, today, 3)

    Sheet(if (existing == null) "Add holiday" else "Edit holiday", onDismiss) {
        Field("Name", name, { name = it }, placeholder = "Labor Day")
        Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            Text("DATE", style = Ink.type.eyebrow, color = Ink.colors.faint)
            Segmented(DATE_KIND_LABELS, DATE_KINDS.indexOf(kind)) { index ->
                kind = DATE_KINDS[index]
                day = dayIn(kind, month, day)
            }
        }
        when (kind) {
            DateKind.FIXED -> {
                PickField("Month", MONTH_LABELS[month - 1], "", null, onClick = { picking = HolidayPick.MONTH })
                PickField("Day", dayIn(kind, month, day).toString(), "", null, onClick = { picking = HolidayPick.DAY })
            }
            DateKind.WEEKDAY -> {
                PickField("Which", NTH_LABELS[NTHS.indexOf(nth)], "", null, onClick = { picking = HolidayPick.WHICH })
                PickField("Weekday", WEEKDAY_LABELS[weekday - 1], "", null, onClick = { picking = HolidayPick.WEEKDAY })
                PickField("Month", MONTH_LABELS[month - 1], "", null, onClick = { picking = HolidayPick.MONTH })
            }
            DateKind.LUNAR -> {
                PickField("Lunar month", month.toString(), "", null, onClick = { picking = HolidayPick.LUNAR_MONTH })
                PickField("Day", dayIn(kind, month, day).toString(), "", null, onClick = { picking = HolidayPick.LUNAR_DAY })
            }
        }
        if (draft.canFallOnWeekend) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
                Text("If it falls on a weekend", style = Ink.type.bodySmall, color = Ink.colors.muted)
                Segmented(
                    listOf("Week before", "Week after"),
                    if (weekendSide == WeekendSide.BEFORE) 0 else 1,
                ) { index ->
                    weekendSide = if (index == 0) WeekendSide.BEFORE else WeekendSide.AFTER
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            Text("NEXT", style = Ink.type.eyebrow, color = Ink.colors.faint)
            upcoming.forEach { occurrence ->
                Text(
                    occurrence.previewLine(),
                    style = Ink.type.mono,
                    color = Ink.colors.body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Field("Usual destination", destination, { destination = it }, placeholder = "Portland")
        AppButton("Save", Modifier.fillMaxWidth(), ButtonKind.PRIMARY, enabled = name.isNotBlank()) {
            onSave(
                Holiday(
                    id = existing?.id ?: Holiday.newId(),
                    name = name.trim(),
                    date = rule,
                    on = existing?.on ?: true,
                    destination = destination.trim().ifEmpty { null },
                    weekendSide = weekendSide,
                ),
            )
            onDismiss()
        }
        if (existing != null) {
            AppButton("Remove", Modifier.fillMaxWidth()) {
                onRemove()
                onDismiss()
            }
        }
    }

    picking?.let { pick ->
        val options = pick.options(month)
        val selected = pick.selected(month, day, nth, weekday)
        ChoiceSheet(pick.title, options, selected, onPick = { index ->
            when (pick) {
                HolidayPick.MONTH -> {
                    month = index + 1
                    day = dayIn(kind, month, day)
                }
                HolidayPick.DAY -> day = index + 1
                HolidayPick.WHICH -> nth = NTHS[index]
                HolidayPick.WEEKDAY -> weekday = index + 1
                HolidayPick.LUNAR_MONTH -> month = index + 1
                HolidayPick.LUNAR_DAY -> day = index + 1
            }
        }) { picking = null }
    }
}

private enum class DateKind { FIXED, WEEKDAY, LUNAR }

private enum class HolidayPick(val title: String) {
    MONTH("Month"),
    DAY("Day"),
    WHICH("Which"),
    WEEKDAY("Weekday"),
    LUNAR_MONTH("Lunar month"),
    LUNAR_DAY("Day"),
    ;

    fun options(month: Int): List<String> = when (this) {
        MONTH -> MONTH_LABELS
        DAY -> (1..monthLength(month)).map { it.toString() }
        WHICH -> NTH_LABELS
        WEEKDAY -> WEEKDAY_LABELS
        LUNAR_MONTH -> (1..12).map { it.toString() }
        LUNAR_DAY -> (1..30).map { it.toString() }
    }

    fun selected(month: Int, day: Int, nth: Int, weekday: Int): Int = when (this) {
        MONTH, LUNAR_MONTH -> month - 1
        DAY -> dayIn(DateKind.FIXED, month, day) - 1
        LUNAR_DAY -> day.coerceIn(1, 30) - 1
        WHICH -> NTHS.indexOf(nth)
        WEEKDAY -> weekday - 1
    }
}

private fun holidayRule(kind: DateKind, month: Int, day: Int, nth: Int, weekday: Int): HolidayDate = when (kind) {
    DateKind.FIXED -> HolidayDate.Fixed(month, dayIn(kind, month, day))
    DateKind.WEEKDAY -> HolidayDate.NthWeekday(month, weekday, nth)
    DateKind.LUNAR -> HolidayDate.Lunar(month, dayIn(kind, month, day))
}

/** February keeps the 29th: the rule is the day, and a year without it is skipped. */
private fun monthLength(month: Int) = when (month) {
    2 -> 29
    4, 6, 9, 11 -> 30
    else -> 31
}

private fun dayIn(kind: DateKind, month: Int, day: Int): Int = when (kind) {
    DateKind.FIXED -> day.coerceIn(1, monthLength(month))
    DateKind.LUNAR -> day.coerceIn(1, 30)
    DateKind.WEEKDAY -> day
}

private fun Holiday.listMeta(today: LocalDate): String {
    val next = HolidayDrafts.next(this, today)?.date?.spoken()
    return if (next == null) date.describe() else "$next · ${date.describe()}"
}

private fun HolidayDrafts.Occurrence.previewLine(): String =
    "${date.spoken()} → trip ${usRange(block.start, block.endInclusive)}"

private const val NEW_REGION = -1
private const val NEW_ALIAS = -1
private const val NEW_HOLIDAY = -1

private val DATE_KINDS = listOf(DateKind.FIXED, DateKind.WEEKDAY, DateKind.LUNAR)
private val DATE_KIND_LABELS = listOf("Same date", "Weekday", "Lunar")
private val NTHS = listOf(1, 2, 3, 4, -1)
private val NTH_LABELS = listOf("1st", "2nd", "3rd", "4th", "Last")
private val MONTH_LABELS = (1..12).map { Month.of(it).getDisplayName(TextStyle.FULL, Locale.ENGLISH) }
private val WEEKDAY_LABELS = (1..7).map { DayOfWeek.of(it).getDisplayName(TextStyle.FULL, Locale.ENGLISH) }
