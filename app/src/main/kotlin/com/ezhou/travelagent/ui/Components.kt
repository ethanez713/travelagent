package com.ezhou.travelagent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ezhou.travelagent.R
import ledger.ChecklistItem
import ledger.ItemResult
import ledger.ReservationType

@Composable
fun Line(
    text: String,
    style: TextStyle,
    color: Color = Colors.text,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) = Text(text, modifier, color, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)

@Composable
fun Meta(text: String, modifier: Modifier = Modifier, color: Color = Colors.muted, maxLines: Int = 1) =
    Line(text, Type.meta, color, modifier, maxLines)

@Composable
fun Tag(text: String, color: Color = Colors.muted) {
    Text(
        text.uppercase(),
        Modifier.border(1.dp, Colors.line, RoundedCornerShape(Radius.bar)).padding(horizontal = 5.dp),
        color,
        style = Type.tag,
        maxLines = 1,
    )
}

@Composable
fun Rule(modifier: Modifier = Modifier) = Spacer(modifier.fillMaxWidth().height(1.dp).background(Colors.line))

/** A hairline drawn over the top edge, so a row carries its own separator. */
@Composable
fun Modifier.ruleAbove(shown: Boolean = true, color: Color = Colors.line): Modifier =
    if (!shown) this else drawBehind { drawRect(color, size = Size(size.width, 1.dp.toPx())) }

fun Modifier.dashedBorder(color: Color, radius: Dp = Radius.bar, width: Dp = 1.5.dp): Modifier = drawBehind {
    val stroke = width.toPx()
    drawRoundRect(
        color,
        topLeft = Offset(stroke / 2, stroke / 2),
        size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius(radius.toPx()),
        style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 2.5.dp.toPx()))),
    )
}

/** Lets content that is laid out [shown] tall take touches over [Space.touch], reaching into the space around it. */
fun Modifier.overhang(shown: Dp): Modifier = layout { measurable, constraints ->
    val target = maxOf(Space.touch, shown).roundToPx()
    val placeable = measurable.measure(constraints.copy(minHeight = target, maxHeight = maxOf(target, constraints.maxHeight)))
    val height = maxOf(shown.roundToPx(), placeable.height - (target - shown.roundToPx()))
    layout(placeable.width, height) { placeable.place(0, (height - placeable.height) / 2) }
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(Colors.surface),
        content = content,
    )
}

/** The label over a list, with a count or a fact at its right. */
@Composable
fun Section(
    text: String,
    trailing: String? = null,
    modifier: Modifier = Modifier,
    side: Dp = Space.side,
    action: (@Composable () -> Unit)? = null,
) {
    // An action brings its own height and side padding.
    val padding = if (action == null) PaddingValues(start = side, end = side, top = 10.dp, bottom = 5.dp) else PaddingValues(start = side)
    Row(
        modifier.fillMaxWidth().padding(padding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Line(text, Type.section, Colors.muted, Modifier.weight(1f).semantics { heading() })
        if (trailing != null) Meta(trailing)
        if (action != null) action()
    }
}

@Composable
fun TopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    onTitle: (() -> Unit)? = null,
    titleAction: String = "Rename",
    color: Color = Colors.text,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).heightIn(min = 44.dp)
            .padding(start = if (onBack == null) Space.side else 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconAction(R.drawable.ic_arrow_left, "Back", tint = color, onClick = onBack)
        Box(
            Modifier.weight(1f).heightIn(min = Space.touch)
                .then(if (onTitle == null) Modifier else Modifier.clickable(onClickLabel = titleAction, onClick = onTitle))
                .padding(vertical = 5.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Line(title, Type.title, color, Modifier.semantics { heading() }, maxLines = 2)
        }
        actions()
    }
}

@Composable
fun IconAction(
    icon: Int,
    label: String,
    enabled: Boolean = true,
    tint: Color = Colors.text,
    size: Dp = 20.dp,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(Space.touch).clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else DISABLED),
        contentAlignment = Alignment.Center,
    ) { Glyph(icon, tint, size, label) }
}

@Composable
fun Glyph(icon: Int, tint: Color = Colors.text, size: Dp = 18.dp, label: String? = null) =
    Icon(painterResource(icon), label, Modifier.size(size), tint)

@Composable
fun Chevron() = Glyph(R.drawable.ic_chevron_right, Colors.faint, 16.dp)

fun typeIcon(type: ReservationType): Int = when (type) {
    ReservationType.FLIGHT -> R.drawable.ic_plane
    ReservationType.RAIL -> R.drawable.ic_train_front
    ReservationType.BUS -> R.drawable.ic_bus
    ReservationType.FERRY -> R.drawable.ic_ship
    ReservationType.LODGING -> R.drawable.ic_bed
    ReservationType.CAR -> R.drawable.ic_car
    ReservationType.DINING -> R.drawable.ic_utensils
    ReservationType.EVENT, ReservationType.ACTIVITY, ReservationType.OTHER -> R.drawable.ic_ticket
}

/** A checklist item by its kind, or by the booking that settled it. */
fun itemIcon(result: ItemResult): Int {
    val settledBy = result.evidence.firstOrNull()?.effective()?.type
    return when (result.item) {
        ChecklistItem.GETTING_THERE, ChecklistItem.GETTING_BACK -> settledBy?.let(::typeIcon) ?: R.drawable.ic_plane
        ChecklistItem.BEDS -> R.drawable.ic_bed
        ChecklistItem.CONNECTIONS -> R.drawable.ic_repeat
        ChecklistItem.GETTING_AROUND -> settledBy?.let(::typeIcon) ?: R.drawable.ic_car
        null -> if (result.state == ItemResult.State.DONE) R.drawable.ic_circle_check else R.drawable.ic_circle
    }
}

@Composable
fun stateColor(state: ItemResult.State): Color = when (state) {
    ItemResult.State.DONE -> Colors.ok
    ItemResult.State.MISSING -> Colors.gap
    ItemResult.State.UNKNOWN -> Colors.soon
    ItemResult.State.NOT_NEEDED, ItemResult.State.HANDLED -> Colors.muted
}

@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    meta: String? = null,
    icon: Int? = null,
    iconTint: Color = Colors.text,
    titleColor: Color = Colors.text,
    minHeight: Dp = 44.dp,
    side: Dp = Space.side,
    rule: Boolean = true,
    metaLines: Int = 1,
    titleLines: Int = 1,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().ruleAbove(rule)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = minHeight)
            .padding(horizontal = side, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (icon != null) Glyph(icon, iconTint)
        Column(Modifier.weight(1f)) {
            Line(title, Type.row, titleColor, maxLines = titleLines)
            if (meta != null) Meta(meta, maxLines = metaLines)
        }
        if (trailing != null) trailing()
    }
}

/** `+ Add region`: the last row of a list you can extend. */
@Composable
fun AddRow(text: String, side: Dp = Space.side, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().ruleAbove().clickable(role = Role.Button, onClick = onClick).heightIn(min = 40.dp)
            .padding(horizontal = side),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Glyph(R.drawable.ic_plus, Colors.link, 15.dp)
        Line(text, Type.button, Colors.link)
    }
}

enum class ButtonKind { PRIMARY, SECONDARY, DANGER }

@Composable
fun AppButton(
    text: String,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.SECONDARY,
    enabled: Boolean = true,
    height: Dp = 34.dp,
    icon: Int? = null,
    onClick: () -> Unit,
) {
    val primary = kind == ButtonKind.PRIMARY
    val ink = when (kind) {
        ButtonKind.PRIMARY -> Colors.onPrimary
        ButtonKind.SECONDARY -> Colors.text
        ButtonKind.DANGER -> Colors.gap
    }
    val shape = RoundedCornerShape(Radius.control)
    Box(
        modifier.heightIn(min = Space.touch).alpha(if (enabled) 1f else DISABLED)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick, indication = null, interactionSource = null),
        contentAlignment = Alignment.Center,
        propagateMinConstraints = true,
    ) {
        Box(
            Modifier.padding(vertical = maxOf(0.dp, (Space.touch - height) / 2)).heightIn(min = height).clip(shape)
                .background(if (primary) Colors.primary else Colors.control)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (icon != null) Glyph(icon, ink, 17.dp)
                Line(text, Type.button, ink)
            }
        }
    }
}

/** A word that acts: `Add`, `Clear`, `Restore`. */
@Composable
fun TextAction(text: String, label: String? = null, color: Color = Colors.link, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = Space.touch).clip(RoundedCornerShape(Radius.control))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp)
            .then(if (label == null) Modifier else Modifier.semantics { contentDescription = label }),
        contentAlignment = Alignment.Center,
    ) { Line(text, Type.button, color) }
}

@Composable
fun Toggle(checked: Boolean, label: String, onChange: (Boolean) -> Unit) {
    val track = if (checked) Colors.ok else Colors.control
    Box(
        Modifier.size(width = 48.dp, height = Space.touch)
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(
            Modifier.size(40.dp, 24.dp).clip(CircleShape).background(track)
                .then(if (checked) Modifier else Modifier.border(1.dp, Colors.faint, CircleShape))
                .padding(3.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) { Spacer(Modifier.size(18.dp).background(if (checked) Colors.background else Colors.muted, CircleShape)) }
    }
}

/** Buttons side by side, the first taking the spare width. When their words do not all fit, it gets a line of its own. */
@Composable
fun ButtonRow(modifier: Modifier = Modifier, buttons: @Composable () -> Unit) {
    Layout(buttons, modifier.fillMaxWidth()) { measurables, constraints ->
        val gap = 6.dp.roundToPx()
        val width = constraints.maxWidth
        val natural = measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val rest = natural.drop(1).sum() + gap * (natural.size - 1)
        val stacked = natural.first() + rest > width
        val others = measurables.drop(1).mapIndexed { index, button ->
            val share = if (stacked) (width - gap * (natural.size - 2)) / (natural.size - 1) else natural[index + 1]
            button.measure(Constraints.fixedWidth(share))
        }
        val first = measurables.first().measure(Constraints.fixedWidth(if (stacked) width else width - rest))
        val second = if (stacked) first.height else 0
        layout(width, second + maxOf(if (stacked) 0 else first.height, others.maxOfOrNull { it.height } ?: 0)) {
            first.placeRelative(0, 0)
            var x = if (stacked) 0 else first.width + gap
            others.forEach {
                it.placeRelative(x, second)
                x += it.width + gap
            }
        }
    }
}

@Composable
fun Segmented(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).background(Colors.background)
            .border(1.dp, Colors.line, RoundedCornerShape(Radius.control)),
    ) {
        options.forEachIndexed { index, option ->
            val on = index == selected
            Box(
                Modifier.weight(option.length + 4f).heightIn(min = Space.touch).padding(3.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (on) Colors.primary else Color.Transparent)
                    .clickable(role = Role.RadioButton) { onSelect(index) }
                    .semantics { this.selected = on }
                    .padding(horizontal = 2.dp),
                contentAlignment = Alignment.Center,
            ) { Line(option, Type.button, if (on) Colors.onPrimary else Colors.text) }
        }
    }
}

/** A choice drawn as an icon over a word. */
@Composable
fun RowScope.IconTile(icon: Int, text: String, selected: Boolean, onClick: () -> Unit) {
    val ink = if (selected) Colors.onPrimary else Colors.text
    Column(
        Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(Radius.control))
            .background(if (selected) Colors.primary else Colors.control)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Glyph(icon, ink)
        Line(text, Type.tinyStrong, ink)
    }
}

@Composable
private fun Labelled(label: String?, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (label != null) Meta(label)
        content()
    }
}

@Composable
private fun fieldFrame(error: Boolean = false): Modifier {
    val shape = RoundedCornerShape(Radius.control)
    return Modifier.fillMaxWidth().heightIn(min = Space.touch).clip(shape).background(Colors.background)
        .border(1.dp, if (error) Colors.gap else Colors.line, shape)
}

@Composable
fun Field(
    label: String?,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    capitals: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    spoken: String? = label,
    /** Opens the keyboard at once, for a sheet that asks for this and nothing else. */
    focused: Boolean = false,
) {
    val focus = remember { FocusRequester() }
    if (focused) LaunchedEffect(Unit) { focus.requestFocus() }
    var typed by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (typed.text != value) typed = TextFieldValue(value, TextRange(value.length))
    Labelled(label, modifier) {
        BasicTextField(
            value = typed,
            onValueChange = {
                typed = it
                if (it.text != value) onChange(it.text)
            },
            singleLine = true,
            textStyle = Type.value.copy(color = Colors.text),
            cursorBrush = SolidColor(Colors.link),
            keyboardOptions = KeyboardOptions(capitalization = capitals),
            modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { if (spoken != null) contentDescription = spoken },
            decorationBox = { inner ->
                Box(fieldFrame().padding(horizontal = 11.dp, vertical = 6.dp), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Line(placeholder, Type.body, Colors.muted)
                    inner()
                }
            },
        )
    }
}

/** A field whose value comes from a sheet: a date, or one of a list. */
@Composable
fun PickField(
    label: String,
    text: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    error: String? = null,
    onClear: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Labelled(label, modifier) {
        Row(fieldFrame(error != null), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.weight(1f).heightIn(min = Space.touch).clickable(role = Role.Button, onClick = onClick)
                    .padding(start = 11.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
                    .semantics { contentDescription = "$label, ${text.ifBlank { placeholder }}" },
                contentAlignment = Alignment.CenterStart,
            ) {
                if (text.isBlank()) Line(placeholder, Type.body, Colors.muted) else Line(text, Type.value)
            }
            if (onClear != null && text.isNotBlank()) {
                IconAction(R.drawable.ic_x, "Clear ${label.lowercase()}", tint = Colors.faint, size = 14.dp, onClick = onClear)
            }
        }
        if (error != null) Meta(error, color = Colors.gap)
    }
}

/**
 * Everything that opens over a screen. [footer] stays put while the rest scrolls, so the way to
 * finish is never below the fold.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(
    title: String,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    header: @Composable RowScope.() -> Unit = {},
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    /** Rows that run edge to edge set this off and pad themselves. */
    padded: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.statusBarsPadding(),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
        containerColor = Colors.surface,
        contentColor = Colors.text,
        scrimColor = Colors.scrim,
        tonalElevation = 0.dp,
        dragHandle = {
            Spacer(Modifier.padding(top = 6.dp, bottom = 2.dp).size(36.dp, 4.dp).background(Colors.faint, CircleShape))
        },
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = Space.side, end = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Line(title, Type.title, modifier = Modifier.semantics { heading() }, maxLines = 2)
                if (subtitle != null) Meta(subtitle, maxLines = 2)
            }
            header()
            IconAction(R.drawable.ic_x, "Close", onClick = onDismiss)
        }
        Column(
            Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(if (padded) PaddingValues(horizontal = Space.side, vertical = 6.dp) else PaddingValues(bottom = 6.dp)),
            verticalArrangement = if (padded) Arrangement.spacedBy(10.dp) else Arrangement.Top,
            content = content,
        )
        if (footer != null) {
            Column(
                Modifier.fillMaxWidth().ruleAbove().padding(horizontal = Space.side, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = footer,
            )
        }
    }
}

/** Cancel and the one thing the sheet is for. */
@Composable
fun SheetButtons(text: String, enabled: Boolean = true, onCancel: () -> Unit, onDone: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppButton("Cancel", Modifier.weight(0.55f), height = 40.dp, onClick = onCancel)
        AppButton(text, Modifier.weight(1f), ButtonKind.PRIMARY, enabled, height = 40.dp, onClick = onDone)
    }
}

@Composable
fun ChoiceSheet(title: String, options: List<String>, selected: Int?, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    Sheet(title, onDismiss, padded = false) {
        options.forEachIndexed { index, option ->
            ChoiceRow(option, null, index == selected) {
                onPick(index)
                onDismiss()
            }
        }
    }
}

@Composable
fun ChoiceRow(text: String, meta: String?, selected: Boolean, rule: Boolean = true, side: Dp = Space.side, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().ruleAbove(rule).clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .heightIn(min = Space.touch).padding(horizontal = side, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Line(text, Type.row, modifier = Modifier.weight(1f, fill = false))
            if (meta != null) Meta(meta)
        }
        if (selected) Glyph(R.drawable.ic_check, Colors.ok, 16.dp)
    }
}

private const val DISABLED = 0.45f

/** A width that holds the same words at every text size. */
@Composable
fun withText(width: Dp): Dp = width * LocalDensity.current.fontScale
