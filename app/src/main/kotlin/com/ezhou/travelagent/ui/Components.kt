package com.ezhou.travelagent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ezhou.travelagent.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import ledger.ItemResult
import ledger.Precision
import ledger.ReservationType
import ledger.WallTime

@Composable
fun TopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    onTitle: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().height(46.dp).padding(start = if (onBack == null) Space.gutter else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconAction(R.drawable.ic_chevron_left, "Back", onClick = onBack)
        Box(
            Modifier.weight(1f).then(
                if (onTitle == null) Modifier
                else Modifier.fillMaxHeight().clickable(role = Role.Button, onClick = onTitle),
            ),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                title,
                style = Ink.type.screenTitle,
                color = Ink.colors.heading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        actions()
    }
}

@Composable
fun IconAction(icon: Int, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(Space.touch)
            .clip(RoundedCornerShape(Radius.row))
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .alpha(if (enabled) 1f else DISABLED),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), label, Modifier.size(20.dp), tint = Ink.colors.muted)
    }
}

@Composable
fun Glyph(icon: Int, tint: Color = Ink.colors.faint, size: Dp = 14.dp) {
    Icon(painterResource(icon), null, Modifier.size(size), tint = tint)
}

/** An uppercase section label; with [expanded] set it is the disclosure for what follows. */
@Composable
fun Eyebrow(
    text: String,
    count: Int? = null,
    expanded: Boolean? = null,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit = {},
) {
    val label = text.uppercase(Locale.ROOT) + if (count != null) " · $count" else ""
    Row(
        modifier.fillMaxWidth()
            .then(
                if (expanded == null) Modifier.padding(vertical = 4.dp)
                else Modifier.clip(RoundedCornerShape(Radius.row))
                    .clickable(role = Role.Button, onClick = onToggle)
                    .heightIn(min = Space.touch)
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = Ink.type.eyebrow, color = Ink.colors.faint, maxLines = 1)
        if (expanded != null) {
            Text(if (expanded) "▲" else "▼", style = Ink.type.eyebrow, color = Ink.colors.textAccent)
        }
    }
}

/** Dashed when [tentative]: the system's mark for something not yet confirmed. */
@Composable
fun PaperCard(tentative: Boolean = false, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(Radius.card)
    val dashed = Ink.colors.borderStrong
    Column(
        modifier.fillMaxWidth()
            .background(Ink.colors.card, shape)
            .then(
                if (tentative) Modifier.drawBehind {
                    drawRoundRect(
                        dashed,
                        cornerRadius = CornerRadius(Radius.card.toPx()),
                        style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
                    )
                } else Modifier.border(1.dp, Ink.colors.borderSubtle, shape)
            )
            .padding(Space.card),
        content = content,
    )
}

/**
 * The dense row: label, value and status on one line. A row that can be tapped pads its
 * target to the touch minimum; one that cannot stays at the reading height.
 */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    meta: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    titleStyle: TextStyle = Ink.type.body,
    titleColor: Color = Ink.colors.body,
    minHeight: Dp? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(Radius.row))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = minHeight ?: if (onClick != null) Space.touch else 28.dp)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (leading != null) Box(Modifier.width(16.dp), contentAlignment = Alignment.Center) { leading() }
        Column(Modifier.weight(1f)) {
            Text(title, style = titleStyle, color = titleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (meta != null) {
                Text(meta, style = Ink.type.monoCaption, color = Ink.colors.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (trailing != null) trailing()
    }
}

@Composable
fun Value(text: String, color: Color = Ink.colors.muted, modifier: Modifier = Modifier) {
    Text(text, modifier, style = Ink.type.monoCaption, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun Chevron() = Glyph(R.drawable.ic_chevron_right)

/** Minimum 48dp, and not clipped: a fixed size here would crop the track. */
@Composable
fun Toggle(checked: Boolean, onChange: (Boolean) -> Unit, label: String) {
    val ink = Ink.colors
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .semantics { contentDescription = label },
        colors = SwitchDefaults.colors(
            checkedThumbColor = ink.onAccent,
            checkedTrackColor = ink.accent,
            checkedBorderColor = ink.accent,
            uncheckedThumbColor = ink.onAccent,
            uncheckedTrackColor = ink.borderDefault,
            uncheckedBorderColor = ink.borderDefault,
        ),
    )
}

@Composable
fun StateMark(state: ItemResult.State) {
    when (state) {
        ItemResult.State.DONE -> Glyph(R.drawable.ic_check, Ink.colors.successText)
        ItemResult.State.MISSING -> Glyph(R.drawable.ic_circle, Ink.colors.warningText)
        ItemResult.State.UNKNOWN -> Glyph(R.drawable.ic_circle_dashed, Ink.colors.infoText)
        ItemResult.State.NOT_NEEDED -> Glyph(R.drawable.ic_circle_slash)
        ItemResult.State.HANDLED -> Glyph(R.drawable.ic_check)
    }
}

fun typeIcon(type: ReservationType): Int = when (type) {
    ReservationType.FLIGHT -> R.drawable.ic_plane
    ReservationType.RAIL -> R.drawable.ic_train_front
    ReservationType.BUS -> R.drawable.ic_bus
    ReservationType.FERRY -> R.drawable.ic_ship
    ReservationType.LODGING -> R.drawable.ic_bed
    ReservationType.CAR -> R.drawable.ic_car
    ReservationType.EVENT, ReservationType.DINING, ReservationType.ACTIVITY, ReservationType.OTHER -> R.drawable.ic_ticket
}

enum class ButtonKind { PRIMARY, SECONDARY, DANGER }

@Composable
fun AppButton(
    text: String,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.SECONDARY,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(Radius.control)
    val (fill, label) = when (kind) {
        ButtonKind.PRIMARY -> Ink.colors.accent to Ink.colors.onAccent
        ButtonKind.SECONDARY -> Ink.colors.card to Ink.colors.heading
        ButtonKind.DANGER -> Ink.colors.card to Ink.colors.textDanger
    }
    val border = when (kind) {
        ButtonKind.SECONDARY -> Ink.colors.borderDefault
        ButtonKind.DANGER -> Ink.colors.danger
        ButtonKind.PRIMARY -> null
    }
    // The 36 control sits inside a 44 target, so the visible button keeps the system's height.
    Box(
        modifier.heightIn(min = Space.touch)
            .alpha(if (enabled) 1f else DISABLED)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick, indication = null, interactionSource = null),
        contentAlignment = Alignment.Center,
        propagateMinConstraints = true,
    ) {
        Box(
            Modifier.requiredHeight(36.dp)
                .background(fill, shape)
                .then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = Ink.type.control, color = label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    placeholder: String = "",
    error: String? = null,
    /** What the entry was read as; an [error] takes its place. */
    reading: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(Radius.control)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
        Text(label.uppercase(Locale.ROOT), style = Ink.type.eyebrow, color = Ink.colors.faint)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = (if (mono) Ink.type.mono else Ink.type.body).copy(color = Ink.colors.heading),
            cursorBrush = SolidColor(Ink.colors.accent),
            keyboardOptions = KeyboardOptions(
                capitalization = if (mono) KeyboardCapitalization.None else KeyboardCapitalization.Sentences,
            ),
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { inner ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Space.touch)
                        .background(Ink.colors.card, shape)
                        .border(1.dp, if (error == null) Ink.colors.borderStrong else Ink.colors.danger, shape)
                        .padding(start = 10.dp, end = if (trailing == null) 10.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text(
                                placeholder,
                                style = if (mono) Ink.type.mono else Ink.type.body,
                                color = Ink.colors.faint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    }
                    if (trailing != null) trailing()
                }
            },
        )
        if (error != null) Text(error, style = Ink.type.bodySmall, color = Ink.colors.textDanger)
        else if (reading != null) Text(reading, style = Ink.type.bodySmall, color = Ink.colors.muted)
    }
}

@Composable
fun PickField(
    label: String,
    text: String,
    placeholder: String,
    error: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onClear: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(Radius.control)
    val clear = onClear?.takeIf { text.isNotBlank() }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
        Text(label.uppercase(Locale.ROOT), style = Ink.type.eyebrow, color = Ink.colors.faint)
        Row(
            Modifier.fillMaxWidth().heightIn(min = Space.touch)
                .clip(shape)
                .background(Ink.colors.card, shape)
                .border(1.dp, if (error == null) Ink.colors.borderStrong else Ink.colors.danger, shape),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.weight(1f).heightIn(min = Space.touch)
                    .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
                    .padding(start = 10.dp, end = if (clear == null) 10.dp else 0.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    if (text.isBlank()) placeholder else text,
                    style = Ink.type.mono,
                    color = if (text.isBlank()) Ink.colors.faint else Ink.colors.heading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (clear != null) IconAction(R.drawable.ic_x, "Clear", onClick = clear)
        }
        if (error != null) Text(error, style = Ink.type.bodySmall, color = Ink.colors.textDanger)
    }
}

/**
 * The picker's millis are UTC midnights. A device zone west of Greenwich would otherwise
 * store the previous day.
 */
private fun LocalDate.toPickerMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun pickerDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

/** The range picker throws when the end falls before the start. */
private fun rangeMillis(start: LocalDate?, end: LocalDate?): Pair<Long?, Long?> {
    val from = start?.toPickerMillis()
    val to = end?.toPickerMillis()
    return if (from != null && to != null && to < from) Pair(to, from) else Pair(from, to)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateRangeSheet(
    start: LocalDate?,
    end: LocalDate?,
    onDismiss: () -> Unit,
    onPick: (LocalDate?, LocalDate?) -> Unit,
) {
    val (startMillis, endMillis) = rangeMillis(start, end)
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = startMillis,
        initialSelectedEndDateMillis = endMillis,
    )
    Sheet("Dates", onDismiss) {
        DateRangePicker(
            state = state,
            modifier = Modifier.fillMaxWidth().height(512.dp),
            colors = datePickerColors(),
            title = null,
            headline = null,
            showModeToggle = false,
        )
        AppButton(
            "Done",
            Modifier.fillMaxWidth(),
            ButtonKind.PRIMARY,
            enabled = state.selectedStartDateMillis != null,
        ) {
            onPick(
                state.selectedStartDateMillis?.let(::pickerDate),
                state.selectedEndDateMillis?.let(::pickerDate),
            )
            onDismiss()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateTimeSheet(
    initial: WallTime?,
    defaultTimed: Boolean,
    onDismiss: () -> Unit,
    onPick: (WallTime) -> Unit,
) {
    val withTimeAtOpen = when (initial?.precision) {
        Precision.DATETIME -> true
        Precision.DATE -> false
        null -> defaultTimed
    }
    var withTime by remember { mutableStateOf(withTimeAtOpen) }
    val dateState = rememberDatePickerState(initialSelectedDateMillis = initial?.date?.toPickerMillis())
    val seeded = initial?.takeIf { it.precision == Precision.DATETIME }
    val timeState = rememberTimePickerState(
        initialHour = seeded?.value?.hour ?: 8,
        initialMinute = seeded?.value?.minute ?: 0,
        is24Hour = false,
    )
    Sheet("Date", onDismiss) {
        DatePicker(
            state = dateState,
            modifier = Modifier.fillMaxWidth().height(512.dp),
            colors = datePickerColors(),
            title = null,
            headline = null,
            showModeToggle = false,
        )
        Segmented(listOf("Date only", "With time"), if (withTime) 1 else 0) { withTime = it == 1 }
        if (withTime) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TimeInput(state = timeState, colors = timeInputColors())
            }
        }
        AppButton(
            "Done",
            Modifier.fillMaxWidth(),
            ButtonKind.PRIMARY,
            enabled = dateState.selectedDateMillis != null,
        ) {
            val millis = dateState.selectedDateMillis ?: return@AppButton
            val day = pickerDate(millis)
            val zone = initial?.timezone
            val picked = if (withTime) {
                WallTime.dateTime(day.atTime(timeState.hour, timeState.minute), zone)
            } else {
                WallTime.date(day, zone)
            }
            onPick(picked)
            onDismiss()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun datePickerColors() = DatePickerDefaults.colors(
    containerColor = Ink.colors.raised,
    titleContentColor = Ink.colors.muted,
    headlineContentColor = Ink.colors.heading,
    weekdayContentColor = Ink.colors.muted,
    subheadContentColor = Ink.colors.body,
    navigationContentColor = Ink.colors.heading,
    yearContentColor = Ink.colors.body,
    disabledYearContentColor = Ink.colors.faint,
    currentYearContentColor = Ink.colors.textAccent,
    selectedYearContentColor = Ink.colors.onAccent,
    disabledSelectedYearContentColor = Ink.colors.onAccent.copy(alpha = 0.45f),
    selectedYearContainerColor = Ink.colors.accent,
    disabledSelectedYearContainerColor = Ink.colors.accent.copy(alpha = 0.45f),
    dayContentColor = Ink.colors.heading,
    disabledDayContentColor = Ink.colors.faint,
    selectedDayContentColor = Ink.colors.onAccent,
    disabledSelectedDayContentColor = Ink.colors.onAccent.copy(alpha = 0.45f),
    selectedDayContainerColor = Ink.colors.accent,
    disabledSelectedDayContainerColor = Ink.colors.accent.copy(alpha = 0.45f),
    todayContentColor = Ink.colors.textAccent,
    todayDateBorderColor = Ink.colors.accent,
    dayInSelectionRangeContentColor = Ink.colors.heading,
    dayInSelectionRangeContainerColor = Ink.colors.tintSoft,
    dividerColor = Ink.colors.borderSubtle,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun timeInputColors() = TimePickerDefaults.colors(
    clockDialColor = Ink.colors.bgSunken,
    clockDialSelectedContentColor = Ink.colors.onAccent,
    clockDialUnselectedContentColor = Ink.colors.heading,
    selectorColor = Ink.colors.accent,
    containerColor = Ink.colors.raised,
    periodSelectorBorderColor = Ink.colors.borderStrong,
    periodSelectorSelectedContainerColor = Ink.colors.accent,
    periodSelectorUnselectedContainerColor = Ink.colors.bgSunken,
    periodSelectorSelectedContentColor = Ink.colors.onAccent,
    periodSelectorUnselectedContentColor = Ink.colors.heading,
    timeSelectorSelectedContainerColor = Ink.colors.accent,
    timeSelectorUnselectedContainerColor = Ink.colors.bgSunken,
    timeSelectorSelectedContentColor = Ink.colors.onAccent,
    timeSelectorUnselectedContentColor = Ink.colors.heading,
)

/** One value from a list. The marked row is the current one; a tap picks it and closes. */
@Composable
fun ChoiceSheet(
    title: String,
    options: List<String>,
    selected: Int?,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    Sheet(title, onDismiss) {
        options.forEachIndexed { index, option ->
            ListRow(
                title = option,
                trailing = if (index == selected) ({ Glyph(R.drawable.ic_check, Ink.colors.textAccent) }) else null,
                onClick = {
                    onPick(index)
                    onDismiss()
                },
            )
        }
    }
}

/** A bottom sheet sized to what it carries. Phone surfaces raise this, never a dialog. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(title: String?, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
        containerColor = Ink.colors.raised,
        contentColor = Ink.colors.body,
        scrimColor = Ink.colors.scrim,
        tonalElevation = 0.dp,
        dragHandle = {
            Box(
                Modifier.padding(top = 8.dp, bottom = 4.dp).size(34.dp, 4.dp)
                    .background(Ink.colors.borderStrong, RoundedCornerShape(Radius.chip)),
            )
        },
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = Space.gutter, end = Space.gutter, bottom = Space.gutter),
            verticalArrangement = Arrangement.spacedBy(Space.sibling),
        ) {
            if (title != null) {
                Text(title, style = Ink.type.cardTitle, color = Ink.colors.heading, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            content()
        }
    }
}

/** The highlighter pass: a flat band behind the lower 38% of one short phrase. */
@Composable
fun Marker(text: String, style: TextStyle, color: Color = Ink.colors.heading) {
    val band = Ink.colors.marker
    Text(
        text,
        Modifier.drawBehind {
            drawRect(band, topLeft = Offset(0f, size.height * 0.62f), size = Size(size.width, size.height * 0.38f))
        },
        style = style,
        color = color,
        maxLines = 1,
    )
}

@Composable
fun Tag(text: String) {
    val shape = RoundedCornerShape(50)
    Text(
        text,
        Modifier.border(1.dp, Ink.colors.borderDefault, shape).padding(horizontal = 6.dp, vertical = 1.dp),
        style = Ink.type.eyebrow,
        color = Ink.colors.muted,
        maxLines = 1,
    )
}

@Composable
fun MonthBadge(text: String, monthsOut: Int, modifier: Modifier = Modifier) {
    val (soft, solid) = Ink.colors.months[monthsOut]
    val shape = RoundedCornerShape(50)
    Text(
        text,
        modifier.background(soft, shape).padding(horizontal = 6.dp, vertical = 1.dp),
        style = Ink.type.monoCaption,
        color = solid,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Two or three views of one surface; the selected segment is raised off the sunken track. */
@Composable
fun Segmented(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val track = RoundedCornerShape(Radius.control)
    val segment = RoundedCornerShape(Radius.row)
    Box(modifier.fillMaxWidth().height(Space.touch), contentAlignment = Alignment.Center) {
        Row(Modifier.fillMaxWidth().height(30.dp).background(Ink.colors.bgSunken, track).padding(2.dp)) {
            options.forEachIndexed { index, label ->
                val on = index == selected
                Box(
                    Modifier.weight(1f).height(26.dp)
                        .then(
                            if (on) Modifier.background(Ink.colors.card, segment).border(1.dp, Ink.colors.borderSubtle, segment)
                            else Modifier
                        )
                        .clip(segment)
                        .clickable(role = Role.Tab) { onSelect(index) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = Ink.type.control, color = if (on) Ink.colors.heading else Ink.colors.muted, maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun Rule() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.colors.rule))
}

@Composable
fun Gap(height: Dp = Space.sibling) {
    Spacer(Modifier.height(height))
}

private const val DISABLED = 0.45f
