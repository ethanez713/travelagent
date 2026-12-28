package com.ezhou.travelagent.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ezhou.travelagent.R
import kotlin.math.absoluteValue
import ledger.ChecklistItem
import ledger.Cities
import ledger.ItemResult
import ledger.RibbonPiece
import ledger.TripView
import ledger.isOpen
import ledger.itemOf
import ledger.name

/** Where a ribbon is drawn decides its size, its ground and what its open nights say. */
enum class RibbonKind(val height: Dp, val tile: Dp, val icon: Dp) {
    CARD(26.dp, 24.dp, 13.dp),
    HEAD(32.dp, 30.dp, 15.dp),
    BOOKING(28.dp, 26.dp, 14.dp),
}

/**
 * A trip's checklist drawn as the trip: getting around in a tile of its own, then the ribbon. With [onItem],
 * a tap on any part opens the item it answers for.
 */
@Composable
fun TripRibbon(
    view: TripView,
    kind: RibbonKind,
    words: (RibbonPiece) -> List<String>,
    under: ((RibbonPiece) -> String?)? = null,
    onItem: ((ItemResult) -> Unit)? = null,
) {
    val pieces = listOfNotNull(view.endPiece(ChecklistItem.GETTING_THERE)) + view.ribbon +
        listOfNotNull(view.endPiece(ChecklistItem.GETTING_BACK))
    val around = view.item(ChecklistItem.GETTING_AROUND)
    if (around == null && pieces.isEmpty()) return
    val spoken = listOfNotNull(around?.spoken()) + pieces.map { it.spoken(view) }
    Row(
        if (onItem != null) Modifier.fillMaxWidth()
        else Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken.joinToString(". ") },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (around != null) {
            Piece(kind, AROUND_WIDTH, around.spoken(), onItem?.let { tap -> { tap(around) } }) {
                StateTile(around, itemIcon(around), kind, Radius.around, if (kind == RibbonKind.HEAD) TripHead.blueCity else Colors.leg)
            }
        }
        Pieces(
            pieces, kind, words, under,
            stateOf = view::itemOf,
            spoken = { it.spoken(view) },
            onPiece = onItem?.let { tap -> { piece -> view.itemOf(piece)?.let(tap) } },
        )
    }
}

/** Where the ribbon alone would say nothing: a way there or back you settled, or a trip with no dates to draw. */
private fun TripView.endPiece(item: ChecklistItem): RibbonPiece? {
    val result = item(item)?.takeIf { it.isMarked || ribbon.isEmpty() && it.isOpen } ?: return null
    return RibbonPiece.NoRide(item, unclear = result.state == ItemResult.State.UNKNOWN)
}

/** A trip as the nights and rides it is made of, each night as wide as the next. */
@Composable
fun RibbonBar(ribbon: List<RibbonPiece>, kind: RibbonKind, words: (RibbonPiece) -> List<String>) {
    if (ribbon.isEmpty()) return
    val spoken = ribbon.joinToString(", ") { it.spoken() }
    Box(Modifier.clearAndSetSemantics { contentDescription = spoken }) {
        Pieces(ribbon, kind, words, under = null, stateOf = { null }, spoken = { it.spoken() }, onPiece = null)
    }
}

@Composable
private fun Pieces(
    ribbon: List<RibbonPiece>,
    kind: RibbonKind,
    /** The words for a piece, longest first; the first that fits is shown. */
    words: (RibbonPiece) -> List<String>,
    /** Sits under the ribbon, at each piece's left edge. */
    under: ((RibbonPiece) -> String?)?,
    stateOf: (RibbonPiece) -> ItemResult?,
    spoken: (RibbonPiece) -> String,
    onPiece: ((RibbonPiece) -> Unit)?,
) {
    if (ribbon.isEmpty()) return
    val tones = cityTones(ribbon, Colors.cities).let { found ->
        if (kind == RibbonKind.HEAD) found.mapValues { if (it.value == Colors.cities.first()) TripHead.blueCity else it.value } else found
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val widths = ribbonWidths(ribbon, maxWidth, kind.tile)
        Column {
            Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                ribbon.forEachIndexed { index, piece ->
                    Piece(kind, widths[index], spoken(piece), onPiece?.let { tap -> { tap(piece) } }) {
                        PieceTile(piece, stateOf(piece), kind, words(piece), tones, widths[index])
                    }
                }
            }
            if (under != null) {
                Row(
                    Modifier.padding(top = 3.dp).clearAndSetSemantics {},
                    horizontalArrangement = Arrangement.spacedBy(GAP),
                ) {
                    ribbon.forEachIndexed { index, piece ->
                        Text(
                            under(piece).orEmpty(),
                            Modifier.width(widths[index]).padding(start = 1.dp),
                            TripHead.muted,
                            style = Type.tiny,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Clip,
                        )
                    }
                }
            }
        }
    }
}

/** The touch area and the spoken words around one tile. */
@Composable
private fun Piece(kind: RibbonKind, width: Dp, spoken: String, onClick: (() -> Unit)?, content: @Composable () -> Unit) {
    if (onClick == null) return Box(Modifier.width(width).height(kind.height)) { content() }
    Box(
        Modifier.width(width).overhang(kind.height).clip(SHAPE)
            .clickable(onClickLabel = "Open", role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = spoken
                role = Role.Button
                onClick("Open") { onClick(); true }
            },
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.width(width).height(kind.height)) { content() } }
}

@Composable
private fun PieceTile(
    piece: RibbonPiece,
    result: ItemResult?,
    kind: RibbonKind,
    words: List<String>,
    tones: Map<String?, Color>,
    width: Dp,
) {
    val head = kind == RibbonKind.HEAD
    val gap = if (head) TripHead.gap else Colors.gap
    val unclear = if (head) TripHead.gap else Colors.soon
    val leg = if (head) TripHead.leg else Colors.leg
    val frame = Modifier.fillMaxSize()
    when (piece) {
        is RibbonPiece.Ride -> Tile(frame.background(leg, SHAPE)) { Glyph(typeIcon(piece.type), Colors.onTile, kind.icon) }
        is RibbonPiece.NoRide ->
            if (result != null) StateTile(result, R.drawable.ic_plane, kind, Radius.bar, leg)
            else {
                val tint = if (piece.unclear) unclear else gap
                Tile(frame.dashedBorder(tint)) { Glyph(R.drawable.ic_plane, tint, kind.icon) }
            }
        is RibbonPiece.Break -> when (piece.link) {
            RibbonPiece.Break.Link.OPEN -> Connector(gap, dashed = true)
            RibbonPiece.Break.Link.UNCLEAR -> Connector(unclear, dashed = true)
            RibbonPiece.Break.Link.SETTLED -> Connector(if (head) TripHead.muted else Colors.faint, dashed = false)
        }
        is RibbonPiece.Nights -> Box(
            frame.background(tones[piece.city] ?: Colors.cities.first(), SHAPE),
            contentAlignment = Alignment.CenterStart,
        ) { Fitting(words, width, if (head) Type.rowSmall else Type.metaStrong, Colors.onTile) }
        is RibbonPiece.NoBed -> {
            val tint = if (piece.unclear) unclear else gap
            Tile(frame.dashedBorder(tint)) { Fitting(words, width, if (head) Type.rowSmall else Type.metaStrong, tint) }
        }
    }
}

/** Filled once it is booked or handled, dashed while it is missing, an outline when it is not needed. */
@Composable
private fun StateTile(result: ItemResult, icon: Int, kind: RibbonKind, radius: Dp, fill: Color) {
    val head = kind == RibbonKind.HEAD
    val frame = Modifier.fillMaxSize()
    val quiet = if (head) TripHead.muted else Colors.muted
    val tint = when (result.state) {
        ItemResult.State.MISSING -> if (head) TripHead.gap else Colors.gap
        ItemResult.State.UNKNOWN -> if (head) TripHead.gap else Colors.soon
        ItemResult.State.NOT_NEEDED -> quiet
        ItemResult.State.DONE, ItemResult.State.HANDLED -> Colors.onTile
    }
    val ground = when (result.state) {
        ItemResult.State.MISSING, ItemResult.State.UNKNOWN -> frame.dashedBorder(tint, radius)
        ItemResult.State.NOT_NEEDED -> frame.border(1.dp, if (head) quiet else Colors.line, RoundedCornerShape(radius))
        ItemResult.State.DONE, ItemResult.State.HANDLED -> frame.background(fill, RoundedCornerShape(radius))
    }
    Tile(ground) { Glyph(icon, tint, if (radius == Radius.around) kind.icon + 2.dp else kind.icon) }
}

/** The way between two places that do not meet. */
@Composable
private fun Connector(color: Color, dashed: Boolean) = Canvas(Modifier.fillMaxSize()) {
    val dashes = if (dashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null
    drawLine(color, Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx(), pathEffect = dashes)
}

@Composable
private fun Tile(modifier: Modifier, content: @Composable () -> Unit) =
    Box(modifier.clip(SHAPE), contentAlignment = Alignment.Center) { content() }

/** The longest of [words] that fits whole; failing all, the shortest, cut short. */
@Composable
fun Fitting(words: List<String>, width: Dp, style: TextStyle, color: Color, inset: Dp = 6.dp) {
    val measurer = rememberTextMeasurer()
    val side = inset.coerceAtMost(width / 12)
    val room = with(LocalDensity.current) { (width - side * 2).toPx() }
    val chosen = words.firstOrNull { measurer.measure(it, style, maxLines = 1).size.width <= room }
        ?: words.minByOrNull { it.length } ?: return
    Text(chosen, Modifier.padding(horizontal = side), color, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Rides keep their tile while there is room, and nights share the rest by how many they are. */
internal fun ribbonWidths(ribbon: List<RibbonPiece>, total: Dp, tile: Dp): List<Dp> {
    val room = total - GAP * (ribbon.size - 1)
    val nightCounts = ribbon.map { it.nightCount }
    val rides = nightCounts.count { it == 0 }
    if (rides == ribbon.size) return ribbon.map { room / ribbon.size }
    val stays = ribbon.size - rides
    val tileWidth = minOf(tile, room / (rides + stays * STAY_TO_TILE))
    val least = tileWidth * STAY_TO_TILE
    val spare = room - tileWidth * rides - least * stays
    val nights = nightCounts.sum()
    return nightCounts.map { if (it == 0) tileWidth else least + spare * (it.toFloat() / nights) }
}

private val RibbonPiece.nightCount: Int
    get() = when (this) {
        is RibbonPiece.Nights -> nights.size
        is RibbonPiece.NoBed -> nights.size
        else -> 0
    }

/** A city keeps its colour from one screen to the next, and two on one trip never share while there are enough. */
internal fun cityTones(ribbon: List<RibbonPiece>, palette: List<Color>): Map<String?, Color> {
    val cities = ribbon.filterIsInstance<RibbonPiece.Nights>().map { it.city }.distinct()
    val first = (cities.firstOrNull().hashCode() % palette.size).absoluteValue
    return cities.withIndex().associate { (index, city) -> city to palette[(first + index) % palette.size] }
}

fun RibbonPiece.Nights.words(cities: Cities): List<String> {
    val name = stay?.name(cities) ?: note
    return listOfNotNull(listOfNotNull(city, name).distinct().joinToString(", ").ifEmpty { null }, city, name).distinct()
}

private fun RibbonPiece.spoken(): String = when (this) {
    is RibbonPiece.Ride -> "${type.label}, booked"
    is RibbonPiece.NoRide -> if (item == ChecklistItem.GETTING_THERE) "no way there" else "no way back"
    is RibbonPiece.Break -> when (link) {
        RibbonPiece.Break.Link.OPEN -> "links do not meet, $text"
        RibbonPiece.Break.Link.UNCLEAR -> "link unclear, $text"
        RibbonPiece.Break.Link.SETTLED -> "link settled, $text"
    }
    is RibbonPiece.Nights -> listOf(city ?: "stay", nights(nights.size), note ?: "booked").joinToString(", ")
    is RibbonPiece.NoBed -> nights(nights.size) + if (unclear) ", bed unclear" else ", no bed"
}

/** The words of the item itself where it has more to say than the tile: what settled it, or your note. */
private fun RibbonPiece.spoken(view: TripView): String =
    if (this is RibbonPiece.NoRide) view.itemOf(this)?.spoken() ?: spoken() else spoken()

private val GAP = 2.dp
private val AROUND_WIDTH = 34.dp
private const val STAY_TO_TILE = 1.7f
private val SHAPE = RoundedCornerShape(Radius.bar)
