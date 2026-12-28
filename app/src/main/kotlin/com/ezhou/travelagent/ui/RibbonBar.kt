package com.ezhou.travelagent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ezhou.travelagent.R
import kotlin.math.absoluteValue
import ledger.Cities
import ledger.RibbonPiece
import ledger.name
import ledger.shortLabel

/** Where a ribbon is drawn decides its size, its ground and what its open nights say. */
enum class RibbonKind(val height: Dp, val tile: Dp, val icon: Dp) {
    CARD(26.dp, 24.dp, 13.dp),
    HEAD(32.dp, 30.dp, 15.dp),
    BOOKING(28.dp, 26.dp, 14.dp),
}

/** A trip as the nights and rides it is made of, each night as wide as the next. */
@Composable
fun RibbonBar(
    ribbon: List<RibbonPiece>,
    kind: RibbonKind,
    modifier: Modifier = Modifier,
    /** The words for a piece, longest first; the first that fits is shown. */
    words: (RibbonPiece) -> List<String>,
    /** Sits under the ribbon, at each piece's left edge. */
    under: ((RibbonPiece) -> String?)? = null,
) {
    if (ribbon.isEmpty()) return
    val spoken = ribbon.joinToString(", ") { it.spoken() }
    val tones = cityTones(ribbon, Colors.cities).let { found ->
        if (kind == RibbonKind.HEAD) found.mapValues { if (it.value == Colors.cities.first()) TripHead.blueCity else it.value } else found
    }
    BoxWithConstraints(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }) {
        val widths = ribbonWidths(ribbon, maxWidth, kind.tile)
        androidx.compose.foundation.layout.Column {
            Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                ribbon.forEachIndexed { index, piece ->
                    Piece(piece, kind, words(piece), tones, widths[index])
                }
            }
            if (under != null) {
                Row(Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(GAP)) {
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

@Composable
private fun Piece(piece: RibbonPiece, kind: RibbonKind, words: List<String>, tones: Map<String?, Color>, width: Dp) {
    val head = kind == RibbonKind.HEAD
    val gap = if (head) TripHead.gap else Colors.gap
    val unclear = if (head) TripHead.gap else Colors.soon
    val frame = Modifier.width(width).height(kind.height)
    when (piece) {
        is RibbonPiece.Ride -> Tile(frame.background(if (head) TripHead.leg else Colors.leg, SHAPE)) {
            Glyph(typeIcon(piece.type), Colors.onTile, kind.icon)
        }
        is RibbonPiece.NoRide -> {
            val tint = if (piece.unclear) unclear else gap
            Tile(frame.dashedBorder(tint)) { Glyph(R.drawable.ic_plane, tint, kind.icon) }
        }
        is RibbonPiece.Break -> Tile(frame.dashedBorder(gap)) { Glyph(R.drawable.ic_repeat, gap, kind.icon) }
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
    is RibbonPiece.Ride -> type.label
    is RibbonPiece.NoRide -> if (item == ledger.ChecklistItem.GETTING_THERE) "no way there" else "no way back"
    is RibbonPiece.Break -> text
    is RibbonPiece.Nights -> listOfNotNull(city ?: "stay", nights(nights.size), note).joinToString(", ")
    is RibbonPiece.NoBed -> nights(nights.size) + if (unclear) " unclear" else " with no bed"
}

private val GAP = 2.dp
private const val STAY_TO_TILE = 1.7f
private val SHAPE = RoundedCornerShape(Radius.bar)
