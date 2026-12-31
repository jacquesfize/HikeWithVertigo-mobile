package io.github.jacquesfize.hikewithvertigo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.jacquesfize.hikewithvertigo.R
import io.github.jacquesfize.hikewithvertigo.core.LabelArea
import io.github.jacquesfize.hikewithvertigo.core.LabelBox
import io.github.jacquesfize.hikewithvertigo.core.LabelGroup
import io.github.jacquesfize.hikewithvertigo.core.LabelMark
import io.github.jacquesfize.hikewithvertigo.core.LabelSize
import io.github.jacquesfize.hikewithvertigo.core.Point
import io.github.jacquesfize.hikewithvertigo.core.Section
import io.github.jacquesfize.hikewithvertigo.core.Spot
import io.github.jacquesfize.hikewithvertigo.core.layoutLabels

/** What the map last said about places on screen, in pixels. A new object after each move. */
internal class MapSpots(val sections: List<Spot> = emptyList(), val trail: FloatArray = FloatArray(0))

/**
 * What makes each section difficult, written beside it on the 3D map.
 * Hidden from screen readers: the list of sections says the same, in order.
 * [walkButton] goes inside the label of the chosen section, beside the one that leaves it.
 */
@Composable
internal fun SpotLabels(
    spots: () -> MapSpots, sections: List<Section>, selected: Section?, altitude: (Section) -> Double, area: LabelArea,
    onSelect: (String) -> Unit, onUnselect: () -> Unit, onVisit: (Int, Int) -> Unit, walkButton: (@Composable (Section) -> Unit)?, modifier: Modifier = Modifier,
) = Box(modifier.fillMaxSize().clipToBounds().clearAndSetSemantics {}) {
    val density = LocalDensity.current
    var sizes by remember { mutableStateOf(emptyMap<String, LabelSize>()) }
    // Between the buttons and the profile, a low map cannot hold all criteria: the list has them
    val brief = area.bottom - area.top < 125 * density.fontScale
    LabelSizes(sections, { sizes = it }) { i, s ->
        FullLabel(s, i + 1, s.id == selected?.id, brief, altitude(s), onUnselect, walkButton)
    }

    // Fixed, so that nothing has to be measured while the map moves. Wide enough for "24 to 26".
    val fonts = density.fontScale.coerceAtLeast(1f)
    val short = { g: LabelGroup -> LabelSize(34.0 + (if (g.marks.size > 1) 58 else 24) * fonts, 26.0 * fonts) }
    // A phone has room for fewer labels with their criterion, besides the chosen one
    val details = if (area.right - area.left < 560) 2 else 4

    val seen = spots()
    val labels = remember(seen, sections, selected, area, sizes, density) {
        val places = seen.sections.associateBy { it.id }
        val marks = sections.mapIndexedNotNull { i, s ->
            val spot = places[s.id]?.takeIf { it.visible } ?: return@mapIndexedNotNull null
            val full = sizes[s.id] ?: return@mapIndexedNotNull null
            LabelMark(s.id, i + 1, spot.x.toDouble() / density.density, spot.y.toDouble() / density.density, s.level, s.peakScore, s.id == selected?.id, full)
        }
        val trail = List(seen.trail.size / 2) { Point(seen.trail[2 * it].toDouble() / density.density, seen.trail[2 * it + 1].toDouble() / density.density) }
        layoutLabels(marks, area, trail, details, shortSize = short)
    }

    Canvas(Modifier.fillMaxSize()) {
        for ((group, box) in labels.map { it.group to it.label.box }) {
            val from = Offset(group.x.dp.toPx(), group.y.dp.toPx())
            // The stem joins the closest point of the label
            val to = Offset(
                group.x.coerceIn(box.x + 6, box.x + box.width - 6).dp.toPx(),
                group.y.coerceIn(box.y + 6, box.y + box.height - 6).dp.toPx(),
            )
            drawLine(Color.White, from, to, 4.5.dp.toPx())
            drawLine(Palette.Ink, from, to, 1.75.dp.toPx())
            drawCircle(Palette.Ink, 3.5.dp.toPx(), from)
            drawCircle(Color.White, 3.5.dp.toPx(), from, style = Stroke(1.5.dp.toPx()))
        }
    }
    for ((group, label) in labels) key(group.id) {
        val (first, last) = group.marks.first() to group.marks.last()
        val section = sections[first.n - 1]
        Box(
            Modifier.offset { IntOffset(label.box.x.dp.roundToPx(), label.box.y.dp.roundToPx()) }.clip(Corners).clickable {
                // A group brings the map closer until its sections stand apart
                if (first === last) onSelect(first.id) else onVisit(section.peak, sections[last.n - 1].peak)
            },
        ) {
            if (label.compact) ShortLabel(first.n, last.n, group.level, label.box)
            else FullLabel(section, first.n, group.selected, brief, altitude(section), onUnselect, walkButton)
        }
    }
}

/** Measures the full labels without showing them: their size depends on the language, the settings and the font. */
@Composable
private fun LabelSizes(sections: List<Section>, onSizes: (Map<String, LabelSize>) -> Unit, label: @Composable (Int, Section) -> Unit) =
    Layout({ sections.forEachIndexed { i, s -> key(s.id) { Box(Modifier.layoutId(s.id)) { label(i, s) } } } }) { measurables, _ ->
        onSizes(measurables.associate { m ->
            val size = m.measure(Constraints())
            m.layoutId as String to LabelSize(size.width.toDouble() / density, size.height.toDouble() / density)
        })
        layout(0, 0) {}
    }

@Composable
private fun ShortLabel(n: Int, last: Int, level: Int, box: LabelBox) = Row(
    Modifier.size(box.width.dp, box.height.dp).background(Palette.Panel).border(1.5.dp, Palette.Ink, Corners),
    Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
) {
    Text(if (last > n) stringResource(R.string.map_group, n, last) else "$n", style = Type.Tiny, fontWeight = FontWeight.Bold, maxLines = 1)
    LevelMark(level)
}

/** Every criterion once chosen, unless [brief]; otherwise the main one. */
@Composable
private fun FullLabel(
    section: Section, n: Int, selected: Boolean, brief: Boolean, altitude: Double, onUnselect: () -> Unit, walkButton: (@Composable (Section) -> Unit)?,
) {
    val formats = rememberFormats()
    if (!selected) return Row(
        Modifier.background(Palette.Panel, Corners).border(1.5.dp, Palette.Ink, Corners).widthIn(max = 232.dp).padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
    ) {
        Text("$n", style = Type.Tiny, fontWeight = FontWeight.Bold)
        LevelMark(section.level)
        Text(section.reasons.firstOrNull()?.let { formats.criterion(it) } ?: formats.level(section.level), style = Type.Tiny, fontWeight = FontWeight.Bold)
    }
    Row(
        Modifier.background(Palette.Panel, Corners).border(2.dp, Palette.Primary, Corners).widthIn(max = if (brief) 316.dp else 268.dp).padding(6.dp),
        Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "$n", Modifier.background(Palette.Primary, RoundedCornerShape(3.dp)).padding(horizontal = 6.dp),
            Color.White, style = Type.Small, fontWeight = FontWeight.Bold,
        )
        Column(Modifier.weight(1f, fill = false)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(formats.level(section.level), Modifier.weight(1f, fill = false), style = Type.Small, fontWeight = FontWeight.Bold)
                LevelMark(section.level)
            }
            if (!brief) for (r in section.reasons) Text(formats.criterion(r, withSide = true).capitalised(), style = Type.Tiny, fontWeight = FontWeight.SemiBold)
            if (!brief) Text(
                stringResource(R.string.map_facts, formats.km(section.startDist), formats.length(section.length), formats.metres(altitude)),
                style = Type.Tiny,
            )
        }
        // One above the other, or a narrow phone could not hold the label between the buttons of the map
        val buttons = @Composable {
            walkButton?.invoke(section)
            RoundButton(AppIcon.CLOSE, stringResource(R.string.passage_leave), onUnselect)
        }
        if (brief) buttons() else Column { buttons() }
    }
}
