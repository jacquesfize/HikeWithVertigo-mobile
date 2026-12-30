package io.github.jacquesfize.hikewithvertigo.ui

import io.github.jacquesfize.hikewithvertigo.core.TrackSample
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/* Private copy of web/src/components/profile.ts, without the drawing. */

/** Round axis values covering a range, about [count] of them. */
internal fun ticks(min: Double, max: Double, count: Double): List<Double> {
    if (!(max > min)) return listOf(min)
    val raw = (max - min) / max(1.0, count)
    val power = 10.0.pow(floor(log10(raw)))
    val step = listOf(1, 2, 5, 10).map { it * power }.first { it >= raw * (1 - 1e-9) }
    val first = ceil(min / step - 1e-9).toLong()
    return generateSequence(first) { it + 1 }.map { it * step }.takeWhile { it <= max + step * 1e-6 }.toList()
}

/** Index of the sample closest to a distance; samples are sorted by distance. */
internal fun nearestSample(samples: List<TrackSample>, dist: Double): Int {
    var low = 0
    var high = samples.size - 1
    while (low < high) {
        val mid = (low + high) / 2
        if (samples[mid].dist < dist) low = mid + 1 else high = mid
    }
    return if (low > 0 && dist - samples[low - 1].dist < samples[low].dist - dist) low - 1 else low
}

internal data class Run(val from: Int, val to: Int, val level: Int)

/** Stretches of equal level inside a section. A step between two samples takes the harder one. */
internal fun levelRuns(levels: IntArray, start: Int, end: Int): List<Run> {
    val runs = mutableListOf<Run>()
    for (i in start until end) {
        val level = max(levels[i], levels[i + 1])
        val last = runs.lastOrNull()
        if (last?.level == level) runs[runs.lastIndex] = last.copy(to = i + 1) else runs += Run(i, i + 1, level)
    }
    return runs
}

/** Pieces that can be drawn in one stroke: broken between two GPX segments, points of unknown height left out. */
internal fun strokes(samples: List<TrackSample>, from: Int, to: Int): List<List<Int>> {
    val list = mutableListOf<MutableList<Int>>()
    for (i in from..to) {
        if (!samples[i].ele.isFinite()) continue
        if (list.isEmpty() || samples[i - 1].segment != samples[i].segment) list += mutableListOf<Int>()
        list.last() += i
    }
    return list
}

/** Side of the box of a pin, and its shortest distance to the curve, dp. */
internal const val PIN = 18f
private const val PIN_GAP = 7f

/** The box of a pin starts at [top]; its point touches the curve at [x], [tip]. It [hangs] when it is below the curve. */
internal data class Pin(val x: Float, val top: Float, val tip: Float, val hangs: Boolean)

/**
 * Pin whose point touches the curve at a sample. It stands above the curve, or hangs below near the top,
 * where the section numbers are. On a slope it moves away until the box clears the curve. Units: dp.
 */
internal fun pinAt(samples: List<TrackSample>, index: Int, x: (Double) -> Float, y: (Double) -> Float, top: Float, bottom: Float): Pin? {
    val s = samples.getOrNull(index)?.takeIf { it.ele.isFinite() } ?: return null
    val px = x(s.dist)
    val tip = y(s.ele)
    var high = tip
    var low = tip
    for (step in intArrayOf(-1, 1)) {
        var i = index + step
        while (i in samples.indices && abs(x(samples[i].dist) - px) <= PIN / 2 + 2) {
            val ele = samples[i].ele
            if (ele.isFinite()) {
                high = min(high, y(ele))
                low = max(low, y(ele))
            }
            i += step
        }
    }
    val above = high - PIN_GAP - PIN
    val below = low + PIN_GAP
    val hangs = above < top && below + PIN <= bottom
    return Pin(px, if (hangs) below else max(top, above), tip, hangs)
}
