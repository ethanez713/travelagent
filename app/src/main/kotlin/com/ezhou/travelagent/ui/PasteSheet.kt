package com.ezhou.travelagent.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.ezhou.travelagent.R
import extract.PastedText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ledger.Actions
import ledger.BookingStatus
import ledger.Cities
import ledger.EditableField
import ledger.Ledger
import ledger.ParsedReservation
import ledger.Planner
import ledger.Precision
import ledger.Reservation
import ledger.ReservationType
import ledger.TripView
import ledger.UnreadMail
import ledger.endsBeforeStart
import ledger.holeFor
import ledger.spanText
import ledger.stayCity

/** A booking added by you: pasted and read on the phone, or typed in when that is quicker. */
@Composable
fun AddBookingSheet(
    open: AppSheet.AddBooking,
    ledger: Ledger,
    trips: List<TripView>,
    mail: UnreadMail?,
    phone: Phone,
    act: Act,
    onDismiss: () -> Unit,
) {
    val cities = PlaceNames
    val today = Today
    var pasted by remember { mutableStateOf(Clip("", null)) }
    var quotes by remember { mutableStateOf(emptyList<String>()) }
    // Held as bookings whose edits are your corrections, so a field is changed here as it is on the booking's page.
    var drafts by remember { mutableStateOf<List<Reservation>?>(null) }
    var trip by remember { mutableStateOf(TripChoice(open.trip, byYou = open.trip != null)) }
    var step by remember { mutableStateOf<Step>(Step.Paste) }
    LaunchedEffect(pasted) {
        if (pasted.text.isBlank()) {
            drafts = null
            quotes = emptyList()
            return@LaunchedEffect
        }
        val read = withContext(Dispatchers.Default) { PastedText(today, cities).read(pasted.text, pasted.html) }
        quotes = read.flatMap { it.quotes }
        drafts = read.map { Reservation.of(it.parsed, origin = null) }
    }
    val found = drafts.orEmpty()
    val proposed = found.firstOrNull()?.let { draft -> Planner.propose(draft.effective(), trips.map { it.trip }, ledger, cities) }
    val target = trips.firstOrNull { if (trip.byYou) it.key == trip.key else it.trip.id == proposed?.id }

    fun add(to: TripView?) {
        act { before ->
            found.foldIndexed(before) { index, now, draft ->
                Actions.addManual(now, draft.toKeep(cities), to?.trip?.id, mail?.messageKey?.takeIf { index == 0 })
            }
        }
        onDismiss()
    }

    when (val now = step) {
        Step.Paste -> Unit
        Step.Typed -> return BookingFormSheet(open, found.firstOrNull()?.effective()?.parsed, trips, mail, phone, act, onDismiss)
        Step.Trip -> return TripChoiceSheet(trips, target, onDismiss = { step = Step.Paste }) { trip = TripChoice(it?.key, byYou = true) }
        is Step.Field -> return FieldSheet(
            found[now.booking], now.field,
            onSave = { value ->
                drafts = found.mapIndexed { index, draft -> if (index == now.booking) draft.copy(edits = draft.edits + (now.field to value)) else draft }
            },
            onDismiss = { step = Step.Paste },
            timeWanted = now.time,
        )
    }
    Sheet(
        "Add booking",
        onDismiss,
        subtitle = mail?.let { listOfNotNull(it.subject, it.senderDomain, it.receivedAt.receivedText(today)).joinToString(", ") },
        header = { if (mail != null) AppButton("Open mail") { phone.openLink(mail.link) } },
        footer = if (found.isEmpty()) null else ({
            val several = if (found.size > 1) "Add ${found.size}" else "Add"
            val ready = found.all { it.effective().start != null && !it.isReversed }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (target != null) AppButton("Sort later", Modifier.weight(0.5f), enabled = ready, height = 44.dp) { add(null) }
                AppButton("$several to ${target?.title ?: "Mail"}", Modifier.weight(1f), ButtonKind.PRIMARY, ready, height = 44.dp) { add(target) }
            }
        }),
    ) {
        PasteBox(pasted, quotes, { pasted = it })
        when {
            drafts == null -> Unit
            found.isEmpty() -> Panel {
                ListRow(
                    "Nothing read from it", meta = "paste more of the mail, or type it in", metaLines = 2,
                    icon = R.drawable.ic_triangle_alert, iconTint = Colors.soon, side = 12.dp, rule = false,
                )
            }
            else -> found.forEachIndexed { index, draft ->
                ReadTable(draft, if (found.size > 1) "Booking ${index + 1} of ${found.size}" else "Read from it") { field, time -> step = Step.Field(index, field, time) }
            }
        }
        if (found.isNotEmpty() && trips.isNotEmpty()) TripPanel(target, found.first()) { step = Step.Trip }
        Row(
            Modifier.fillMaxWidth().clickable { step = Step.Typed }.heightIn(min = Space.touch).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Glyph(R.drawable.ic_keyboard, Colors.muted, 17.dp)
            Line("Type it in instead", Type.rowSmall, modifier = Modifier.weight(1f))
            Chevron()
        }
    }
}

private data class Clip(val text: String, val html: String?)

private data class TripChoice(val key: String?, val byYou: Boolean)

private sealed interface Step {
    data object Paste : Step
    data object Typed : Step
    data object Trip : Step
    data class Field(val booking: Int, val field: EditableField, val time: Boolean) : Step
}

private val Reservation.isReversed: Boolean get() = effective().let { endsBeforeStart(it.type, it.start, it.end) }

/** A name is what the lists show, so one the text did not give is made from what it did. */
private fun Reservation.toKeep(cities: Cities): ParsedReservation {
    val parsed = effective().parsed
    if (parsed.title.isNotBlank()) return parsed
    return parsed.copy(title = stayCity(cities)?.let { "${parsed.type.label} in $it" } ?: parsed.type.label)
}

@Composable
private fun PasteBox(pasted: Clip, quotes: List<String>, onChange: (Clip) -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var nothingCopied by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Line("Pasted text", Type.section, Colors.muted, Modifier.weight(1f))
            if (pasted.text.isNotEmpty()) TextAction("Clear", "Clear pasted text") { onChange(Clip("", null)) }
        }
        val shape = RoundedCornerShape(Radius.control)
        val bright = Colors.text
        BasicTextField(
            value = pasted.text,
            onValueChange = { onChange(Clip(it, null)) },
            textStyle = Type.body.copy(color = Colors.muted),
            cursorBrush = SolidColor(Colors.link),
            visualTransformation = remember(quotes, bright) { Quoted(quotes, bright) },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Pasted text" },
            decorationBox = { inner ->
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 72.dp, max = 132.dp).clip(shape).background(Colors.background)
                        .border(1.dp, Colors.line, shape).padding(horizontal = 11.dp, vertical = 9.dp),
                ) {
                    if (pasted.text.isEmpty()) Line("Text of the confirmation", Type.body, Colors.muted)
                    inner()
                }
            },
        )
        AppButton(
            if (pasted.text.isEmpty()) "Paste" else "Paste again",
            Modifier.fillMaxWidth(), ButtonKind.PRIMARY, height = 42.dp, icon = R.drawable.ic_clipboard_paste,
        ) {
            val clip = clipboard(context)
            nothingCopied = clip == null
            focus.clearFocus()
            if (clip != null) onChange(clip)
        }
        if (nothingCopied) Meta("Nothing copied yet")
    }
}

private fun clipboard(context: Context): Clip? {
    val item = context.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0) ?: return null
    val text = item.text?.toString().orEmpty()
    return if (text.isBlank()) null else Clip(text, item.htmlText)
}

/** Brings out the words a field was read from. */
private class Quoted(private val quotes: List<String>, private val color: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val marked = buildAnnotatedString {
            append(text)
            for (quote in quotes.filter { it.isNotBlank() }) {
                val at = text.text.indexOf(quote)
                if (at >= 0) addStyle(SpanStyle(color = color, fontWeight = FontWeight.SemiBold), at, at + quote.length)
            }
        }
        return TransformedText(marked, OffsetMapping.Identity)
    }
}

@Composable
private fun Panel(content: @Composable () -> Unit) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(Colors.background)) { content() }

/** Every field worth having, read or missing, and each one open to change. */
@Composable
private fun ReadTable(draft: Reservation, title: String, onField: (field: EditableField, time: Boolean) -> Unit) {
    val today = Today
    val shown = draft.effective()
    val type = shown.type
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            Line(title, Type.section, Colors.muted, Modifier.weight(1f))
            Meta("on this phone")
        }
        Panel {
            type.wanted(shown).forEachIndexed { index, field ->
                val whole = shown.valueOf(field, today)
                val value = if (field == EditableField.FROM && !type.isLeg) whole.removePrefix("${shown.title}, ") else whole
                ReadRow(field.readLabel(type), value, index > 0) { onField(field, false) }
                val time = if (type != ReservationType.LODGING) null else when (field) {
                    EditableField.START -> shown.start?.let { "In from" to it }
                    EditableField.END -> shown.end?.let { "Out by" to it }
                    else -> null
                }
                if (time != null && time.second.precision == Precision.DATE) ReadRow(time.first, "", true) { onField(field, true) }
            }
        }
        if (draft.isReversed) Meta("Ends before it starts", color = Colors.gap)
    }
}

@Composable
private fun ReadRow(label: String, value: String, rule: Boolean, onClick: () -> Unit) {
    val missing = value.isBlank()
    Row(
        Modifier.fillMaxWidth().ruleAbove(rule).clickable(onClickLabel = if (missing) "Set" else "Change", onClick = onClick)
            .heightIn(min = Space.touch).padding(start = 12.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Line(label, Type.meta, Colors.muted, Modifier.width(withText(88.dp)), maxLines = 2)
        Line(if (missing) "not in the text" else value, Type.row, if (missing) Colors.gap else Colors.text, Modifier.weight(1f), maxLines = 3)
        if (missing) AppButton("Set", height = 30.dp, onClick = onClick) else Glyph(R.drawable.ic_check, Colors.ok, 16.dp, "read")
    }
}

private fun ReservationType.wanted(shown: Reservation): List<EditableField> = listOfNotNull(
    EditableField.TYPE,
    EditableField.STATUS.takeIf { shown.bookingStatus != BookingStatus.CONFIRMED },
    EditableField.TITLE,
    EditableField.START,
    EditableField.END.takeIf { isLeg || this == ReservationType.CAR || this == ReservationType.LODGING },
    EditableField.FROM,
    EditableField.TO.takeIf { isLeg || this == ReservationType.CAR },
    EditableField.CONFIRMATION,
)

private fun EditableField.readLabel(type: ReservationType): String = when {
    this != EditableField.TITLE -> label(type)
    type.isLeg -> type.label
    type == ReservationType.CAR -> "Company"
    else -> "Name"
}

private fun TripView.isApartFrom(draft: Reservation): Boolean {
    val from = start ?: return false
    val days = draft.effective().dateSpan ?: return false
    return days.endInclusive < from || days.start > (end ?: from)
}

@Composable
private fun TripPanel(trip: TripView?, draft: Reservation, onChange: () -> Unit) {
    val meta = trip?.let { view ->
        val hole = view.holeFor(draft, PlaceNames)
        val apart = "not these dates".takeIf { hole == null && view.isApartFrom(draft) }
        listOfNotNull(view.spanText(Today), hole ?: apart).joinToString(", ")
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Line("Trip", Type.section, Colors.muted)
        Panel {
            ListRow(
                trip?.title ?: "None yet", meta = meta ?: "waits in Mail to be sorted", metaLines = 2,
                minHeight = 48.dp, side = 12.dp, rule = false, onClick = onChange,
            ) { Line("Change", Type.metaStrong, Colors.link) }
        }
    }
}

@Composable
private fun TripChoiceSheet(trips: List<TripView>, chosen: TripView?, onDismiss: () -> Unit, onPick: (TripView?) -> Unit) {
    fun pick(view: TripView?) {
        onPick(view)
        onDismiss()
    }
    Sheet("Trip", onDismiss, padded = false) {
        trips.forEach { view -> ChoiceRow(view.title, view.spanText(Today), view.key == chosen?.key) { pick(view) } }
        ChoiceRow("Sort later", "stays in Mail", chosen == null) { pick(null) }
    }
}
