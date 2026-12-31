package io.github.jacquesfize.hikewithvertigo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.jacquesfize.hikewithvertigo.R
import io.github.jacquesfize.hikewithvertigo.core.Equipment
import io.github.jacquesfize.hikewithvertigo.core.LEVEL_WIDTH
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.core.levelRuns
import io.github.jacquesfize.hikewithvertigo.core.nearestSample
import io.github.jacquesfize.hikewithvertigo.core.ticks
import io.github.jacquesfize.hikewithvertigo.state.OpenTrek
import kotlinx.coroutines.flow.StateFlow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val RIGHT = 14f
/** Badges are this high, above the curve. */
private const val BADGE = 20f
private const val HATCH_WIDTH = 1.5f

private class MarkShape(val id: String, val n: Int, val middle: Float, val from: Float, val to: Float, val labelled: Boolean, val runs: List<RunShape>)
private class RunShape(val level: Int, val line: Path, val area: Path)
private class PinShape(val kind: Equipment, val index: Int, val pin: Pin, val outline: Path)

/** Everything that depends on the size but not on the finger, in pixels. */
private class ProfileShapes(
    trek: OpenTrek, scored: ScoredTrek, selected: String?, private val size: Size, private val density: Float,
    fontScale: Float, formats: Formats, measurer: TextMeasurer,
) {
    private val samples = trek.analysis.samples
    private val total = samples.last().dist.takeIf { it > 0 } ?: 1.0
    // Ordinary figures: the others cannot be searched nor copied in a PDF
    private val axis = Type.Tiny.copy(color = Palette.InkSoft, fontFeatureSettings = null)
    val top = (BADGE + 6) * density
    val base = size.height - 18 * density * max(1f, fontScale)

    // At least 100 m of range, so that a flat walk looks flat
    private val low: Double
    private val high: Double
    init {
        val (min, max) = trek.analysis.stats.let { it.minEle to it.maxEle }
        val pad = max((max - min) * 0.06, (100 - (max - min)) / 2)
        low = min - pad
        high = max + pad
    }
    val heights: List<Pair<Double, TextLayoutResult>> =
        ticks(low, high, ((base - top) / (34 * density * max(1f, fontScale))).toInt()).map { it to measurer.measure(formats.metres(it), axis) }
    val left = (heights.maxOfOrNull { it.second.size.width } ?: 0) + 10 * density
    private val right = size.width - RIGHT * density

    fun x(dist: Double) = left + (dist / total * (right - left)).toFloat()
    fun y(ele: Double) = top + ((1 - (ele - low) / (high - low)) * (base - top)).toFloat()
    fun sampleAt(px: Float) = nearestSample(samples, ((px - left) / (right - left)).coerceIn(0f, 1f) * total)

    val distances = ticks(0.0, total / 1000, min(10f, size.width / (72 * density * max(1f, fontScale))).toInt()).mapIndexed { i, km ->
        x(km * 1000) to measurer.measure(if (i == 0) "${formats.numbers.plain(km)} km" else formats.numbers.plain(km), axis)
    }
    val line = path(0, samples.lastIndex, closed = false)
    val area = path(0, samples.lastIndex, closed = true)

    val marks: List<MarkShape> = run {
        var end = Float.NEGATIVE_INFINITY
        scored.sections.mapIndexed { i, s ->
            val x0 = x(s.startDist)
            val x1 = x(s.endDist)
            val middle = (x0 + x1) / 2
            // Numbers that would touch are skipped; the list carries them all
            val labelled = s.id == selected || middle - end >= (BADGE + 2) * density
            if (labelled) end = middle
            val half = max(12 * density, (x1 - x0) / 2)
            MarkShape(s.id, i + 1, middle, middle - half, middle + half, labelled, levelRuns(scored.levels, s.start, s.end).map {
                RunShape(it.level, path(it.from, it.to, closed = false), path(it.from, it.to, closed = true))
            })
        }
    }

    /** Marks that would overlap are skipped; the equipment list carries them all. */
    val pins: List<PinShape> = run {
        var end = Float.NEGATIVE_INFINITY
        trek.equipment.mapNotNull { e ->
            val index = nearestSample(samples, (e.startDist + e.endDist) / 2)
            // The rules of placement are in dp
            val pin = pinAt(samples, index, { x(it) / density }, { y(it) / density }, top / density - 2, base / density - 1)
            if (pin == null || pin.x - end < PIN + 3) return@mapNotNull null
            end = pin.x
            PinShape(e.kind, index, pin, outline(pin))
        }
    }

    private fun path(from: Int, to: Int, closed: Boolean) = Path().apply {
        for (stroke in strokes(samples, from, to)) {
            stroke.forEachIndexed { k, i -> if (k == 0) moveTo(x(samples[i].dist), y(samples[i].ele)) else lineTo(x(samples[i].dist), y(samples[i].ele)) }
            if (closed) {
                lineTo(x(samples[stroke.last()].dist), base)
                lineTo(x(samples[stroke.first()].dist), base)
                close()
            }
        }
    }

    private fun outline(p: Pin): Path {
        val d = density
        val box = Path().apply {
            addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(Offset((p.x - PIN / 2) * d, p.top * d), Size(PIN * d, PIN * d)), CornerRadius(4 * d)))
        }
        // Side of the box facing the curve
        val near = if (p.hangs) p.top else p.top + PIN
        val point = Path().apply {
            moveTo((p.x - 4) * d, near * d)
            lineTo(p.x * d, p.tip * d)
            lineTo((p.x + 4) * d, near * d)
            close()
        }
        return Path.combine(androidx.compose.ui.graphics.PathOperation.Union, box, point)
    }

    fun pinAt(at: Offset) = pins.filter { p ->
        abs(at.x / density - p.pin.x) <= PIN / 2 + 8 && at.y / density in p.pin.top - 8..p.pin.top + PIN + 8
    }.minByOrNull { abs(at.x / density - it.pin.x) }

    fun markAt(at: Offset) = marks.filter { at.x in it.from..it.to && at.y <= base }.minByOrNull { abs(it.middle - at.x) }
}

/**
 * Heights along the trail. The finger is followed on the map; a tap chooses a section or a piece of equipment.
 * Sections are coloured, thicker and hatched more densely with the level: readable without colour.
 */
@Composable
internal fun ElevationProfile(
    trek: OpenTrek, scored: ScoredTrek, selected: String?, hovered: StateFlow<Int?>,
    onHover: (Int?) -> Unit, onSelect: (String) -> Unit, onVisit: (Int) -> Unit, modifier: Modifier = Modifier, here: ShownHere? = null,
) = BoxWithConstraints(modifier) {
    val formats = rememberFormats()
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val size = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
    val shapes = remember(trek, scored, selected, size, density, formats) {
        ProfileShapes(trek, scored, selected, size, density.density, density.fontScale, formats, measurer)
    }
    val current by rememberUpdatedState(shapes)
    val touched by hovered.collectAsStateWithLifecycle()
    val samples = trek.analysis.samples
    val at = touched?.takeIf { it in samples.indices }
    val stats = trek.analysis.stats
    val description = stringResource(R.string.detail_profile, formats.length(stats.length), formats.metres(stats.minEle), formats.metres(stats.maxEle))
    val person = here?.onMap?.collectAsStateWithLifecycle()?.value?.takeIf { it.place != null }
    val personSaid = person?.place?.let { ". " + stringResource(R.string.position_at, formats.km(it.dist)) }.orEmpty()
    val position = (at ?: 0).let { "km ${formats.km(samples[it].dist)}, ${formats.metres(samples[it].ele)}, ${formats.level(scored.levels[it])}" }

    Canvas(
        Modifier.fillMaxSize().semantics {
            contentDescription = description + personSaid
            stateDescription = position
            // Lets TalkBack move along the trail like a slider, about 100 m at a time
            progressBarRangeInfo = ProgressBarRangeInfo((at ?: 0).toFloat(), 0f..samples.lastIndex.toFloat(), max(0, samples.size / 10 - 1))
            setProgress { value ->
                onHover(value.roundToInt().coerceIn(samples.indices))
                true
            }
        }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                onHover(current.sampleAt(down.position.x))
                var moved = false
                var last = down.position
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    last = change.position
                    if ((last - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                    if (!change.pressed) break
                    if (moved) onHover(current.sampleAt(last.x))
                    change.consume()
                }
                onHover(null)
                if (moved) return@awaitEachGesture
                val pin = current.pinAt(last)
                if (pin != null) onVisit(pin.index) else current.markAt(last)?.let { onSelect(it.id) }
            }
        },
    ) {
        drawTrail(shapes, selected, measurer)
        if (at != null) {
            val x = shapes.x(samples[at].dist)
            drawLine(Palette.Ink, Offset(x, shapes.top), Offset(x, shapes.base), 1.dp.toPx())
        }
        // After the cursor, whose line would cross the icons
        drawPins(shapes)
        person?.place?.let { drawPerson(shapes, samples[nearestSample(samples, it.dist)].ele, it.dist, person.here?.fresh == true) }
        if (at != null) drawCursor(shapes, samples[at].ele, scored.levels[at], formats, samples[at].dist, measurer)
    }
}

/** The same drawing on paper: no finger, no chosen section. To be drawn at this [size] and [density]. */
internal fun printedProfile(
    trek: OpenTrek, scored: ScoredTrek, size: Size, density: Density, formats: Formats, measurer: TextMeasurer,
): DrawScope.() -> Unit {
    val shapes = ProfileShapes(trek, scored, null, size, density.density, density.fontScale, formats, measurer)
    return {
        drawTrail(shapes, null, measurer)
        drawPins(shapes)
    }
}

private fun DrawScope.drawTrail(shapes: ProfileShapes, selected: String?, measurer: TextMeasurer) {
    drawAxes(shapes)
    drawPath(shapes.area, Palette.Hill)
    drawPath(shapes.line, Palette.Ink, style = pen(2.dp.toPx()))
    // The selected mark is drawn last, above its neighbours
    for (m in shapes.marks.sortedBy { it.id == selected }) drawMark(m, m.id == selected, shapes, measurer)
}

private fun DrawScope.drawPins(shapes: ProfileShapes) {
    for (p in shapes.pins) {
        drawPath(p.outline, Color.White)
        drawPath(p.outline, Palette.Ink, style = pen(1.2.dp.toPx()))
        equipmentSymbol(p.kind, Offset((p.pin.x - 6.6f).dp.toPx(), (p.pin.top + 2.4f).dp.toPx()), 0.55f.dp.toPx(), 2.6f)
    }
}

private fun pen(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun DrawScope.drawAxes(shapes: ProfileShapes) {
    for ((ele, text) in shapes.heights) {
        val y = shapes.y(ele)
        drawLine(Palette.Ink.copy(alpha = 0.15f), Offset(shapes.left, y), Offset(size.width - RIGHT.dp.toPx(), y), 1.dp.toPx())
        drawText(text, topLeft = Offset(shapes.left - 7.dp.toPx() - text.size.width, y - text.size.height / 2))
    }
    for ((x, text) in shapes.distances) {
        drawText(text, topLeft = Offset(min(x - text.size.width / 2, size.width - text.size.width), size.height - text.size.height))
    }
}

private fun DrawScope.drawMark(mark: MarkShape, selected: Boolean, shapes: ProfileShapes, measurer: TextMeasurer) {
    for (run in mark.runs) hatch(run)
    // Every casing first, so that none cuts the colour of the next stretch
    for (run in mark.runs) drawPath(run.line, Palette.Ink, style = pen((LEVEL_WIDTH[run.level] * 2.6 + 2.5).dp.toPx()))
    for (run in mark.runs) drawPath(run.line, Palette.level(run.level), style = pen((LEVEL_WIDTH[run.level] * 2.6).dp.toPx()))
    if (!mark.labelled) return
    val side = BADGE.dp.toPx()
    val corner = Offset((mark.middle - side / 2).coerceAtMost(size.width - side - 1), 1.dp.toPx())
    val radius = CornerRadius(5.dp.toPx())
    drawRoundRect(if (selected) Palette.Primary else Color.White, corner, Size(side, side), radius)
    if (!selected) drawRoundRect(Palette.Ink, corner, Size(side, side), radius, Stroke(1.5.dp.toPx()))
    // The badge has a fixed size, and so has its number
    val style = TextStyle(color = if (selected) Color.White else Palette.Ink, fontFamily = Type.Body.fontFamily, fontSize = 12.dp.toSp(), fontWeight = FontWeight.Bold)
    val number = measurer.measure(mark.n.toString(), style)
    drawText(number, topLeft = Offset(corner.x + (side - number.size.width) / 2, corner.y + (side - number.size.height) / 2))
}

/** Denser hatching for harder levels: readable without colour. */
private fun DrawScope.hatch(run: RunShape) = clipPath(run.area) {
    val color = Palette.level(run.level)
    drawRect(color.copy(alpha = 0.22f))
    val box = run.area.getBounds()
    val reach = max(box.width, box.height)
    val step = (12 - run.level * 2).dp.toPx() * 0.8f
    rotate(if (run.level % 2 == 1) 45f else -45f, box.center) {
        var x = box.center.x - reach
        while (x < box.center.x + reach) {
            drawLine(color, Offset(x, box.center.y - reach), Offset(x, box.center.y + reach), HATCH_WIDTH.dp.toPx())
            x += step
        }
    }
}

/** Same mark as on the map: hollow once the position is old. */
private fun DrawScope.drawPerson(shapes: ProfileShapes, ele: Double, dist: Double, fresh: Boolean) {
    val x = shapes.x(dist)
    val color = if (fresh) Palette.Here else Palette.InkSoft
    drawLine(color, Offset(x, shapes.top), Offset(x, shapes.base), 2.dp.toPx())
    if (!ele.isFinite()) return
    val at = Offset(x, shapes.y(ele))
    drawCircle(Color.White, 8.dp.toPx(), at)
    if (fresh) drawCircle(color, 6.dp.toPx(), at) else drawCircle(color, 5.dp.toPx(), at, style = Stroke(2.dp.toPx()))
}

private fun DrawScope.drawCursor(
    shapes: ProfileShapes, ele: Double, level: Int, formats: Formats, dist: Double, measurer: TextMeasurer,
) {
    val x = shapes.x(dist)
    if (ele.isFinite()) {
        drawCircle(Color.White, 7.dp.toPx(), Offset(x, shapes.y(ele)))
        drawCircle(Palette.Ink, 5.dp.toPx(), Offset(x, shapes.y(ele)))
    }
    val words = "${formats.metres(ele)}  km\u00a0${formats.km(dist)}" + if (level > 0) "\n${formats.level(level)}" else ""
    val text = measurer.measure(words, Type.Small.copy(color = Color.White, fontWeight = FontWeight.SemiBold))
    val pad = Offset(10.dp.toPx(), 4.dp.toPx())
    val box = Size(text.size.width + 2 * pad.x, text.size.height + 2 * pad.y)
    // On the side that has room, clear of the finger
    val left = if (x > size.width / 2) x - 14.dp.toPx() - box.width else x + 14.dp.toPx()
    val corner = Offset(left.coerceIn(0f, max(0f, size.width - box.width)), 0f)
    drawRoundRect(Palette.Ink, corner, box, CornerRadius(5.dp.toPx()))
    drawText(text, topLeft = corner + pad)
}
