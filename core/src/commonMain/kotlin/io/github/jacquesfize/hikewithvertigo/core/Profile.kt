package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

/** Round axis values covering a range, about [count] of them. */
fun ticks(min: Double, max: Double, count: Int): List<Double> {
    if (!(max > min)) return listOf(min)
    val raw = (max - min) / max(1, count)
    val power = 10.0.pow(floor(log10(raw)))
    val step = listOf(1, 2, 5, 10).map { it * power }.firstOrNull { it >= raw } ?: (10 * power)
    val list = mutableListOf<Double>()
    var i = ceil(min / step - 1e-9)
    while (i * step <= max + step * 1e-6) {
        list += i * step + 0.0 // + 0 turns -0 into 0
        i++
    }
    return list
}

/** Index of the sample closest to a distance; samples are sorted by distance. */
fun nearestSample(samples: List<TrackSample>, dist: Double): Int {
    var low = 0
    var high = samples.size - 1
    while (low < high) {
        val mid = (low + high) / 2
        if (samples[mid].dist < dist) low = mid + 1 else high = mid
    }
    return if (low > 0 && dist - samples[low - 1].dist < samples[low].dist - dist) low - 1 else low
}

/** Sample indexes, both inclusive. */
data class LevelRun(val from: Int, val to: Int, val level: Int)

/** Stretches of equal level inside a section. A step between two samples takes the harder one. */
fun levelRuns(levels: IntArray, start: Int, end: Int): List<LevelRun> {
    val runs = mutableListOf<LevelRun>()
    for (i in start..<end) {
        val level = max(levels[i], levels[i + 1])
        val last = runs.lastOrNull()
        if (last?.level == level) runs[runs.lastIndex] = last.copy(to = i + 1)
        else runs += LevelRun(i, i + 1, level)
    }
    return runs
}

/** Places on the drawing, in pixels. */
interface ProfileScales {
    fun x(dist: Double): Double
    fun y(ele: Double): Double
}

/** One decimal: shorter paths, and finer than any screen. */
private fun short(v: Double): String {
    val tenths = (abs(v) * 10).roundToLong()
    return "${if (v < 0 && tenths > 0) "-" else ""}${tenths / 10}.${tenths % 10}"
}

/** SVG path along samples, lifted between two GPX segments; [base] closes it as an area. */
fun linePath(samples: List<TrackSample>, from: Int, to: Int, scales: ProfileScales, base: Double? = null): String {
    val path = StringBuilder()
    var first = -1
    fun close(last: Int) {
        if (base == null || first < 0) return
        path.append("L${short(scales.x(samples[last].dist))} ${short(base)}L${short(scales.x(samples[first].dist))} ${short(base)}Z")
    }
    for (i in from..to) {
        val s = samples[i]
        if (!s.ele.isFinite()) continue
        val jump = first < 0 || samples.getOrNull(i - 1)?.segment != s.segment
        if (jump) {
            if (first >= 0) close(i - 1)
            first = i
        }
        path.append(if (jump) 'M' else 'L').append(short(scales.x(s.dist))).append(' ').append(short(scales.y(s.ele)))
    }
    close(to)
    return path.toString()
}

/** Side of the box of a pin, and its shortest distance to the curve, dp. */
const val PIN = 18.0
private const val PIN_GAP = 7.0

/** [top]: top of the box. [path]: SVG outline, the box and its point, which touches the curve. */
data class ProfilePin(val x: Double, val top: Double, val path: String)

/**
 * Pin whose point touches the curve at a sample. It stands above the curve, or hangs below
 * near the top, where the section numbers are. On a slope it moves away until the box clears the curve.
 * [roomTop] and [roomBottom] are in the pixels of [scales]; [density] is how many of them make one dp.
 */
fun pinAt(
    samples: List<TrackSample>, index: Int, scales: ProfileScales, roomTop: Double, roomBottom: Double, density: Double = 1.0,
): ProfilePin? {
    val s = samples.getOrNull(index)
    if (s == null || !s.ele.isFinite()) return null
    val side = PIN * density
    val gap = PIN_GAP * density
    val px = scales.x(s.dist)
    val tip = scales.y(s.ele)
    var high = tip
    var low = tip
    for (step in intArrayOf(-1, 1)) {
        var i = index + step
        while (i in samples.indices && abs(scales.x(samples[i].dist) - px) <= side / 2 + 2 * density) {
            val ele = samples[i].ele
            if (ele.isFinite()) {
                high = min(high, scales.y(ele))
                low = max(low, scales.y(ele))
            }
            i += step
        }
    }
    val above = high - gap - side
    val below = low + gap
    val hangs = above < roomTop && below + side <= roomBottom
    val top = if (hangs) below else max(roomTop, above)
    // Side of the box facing the curve, then the opposite one
    val near = if (hangs) top else top + side
    val d = if (hangs) 1 else -1
    val far = near + d * side
    val h = side / 2
    val r = 4 * density
    fun p(dx: Double, py: Double) = "${short(px + dx)} ${short(py)}"
    val path = "M${p(-r, near)}L${p(0.0, tip)}L${p(r, near)}L${p(h - r, near)}Q${p(h, near)} ${p(h, near + d * r)}L${p(h, far - d * r)}Q${p(h, far)} ${p(h - r, far)}" +
        "L${p(r - h, far)}Q${p(-h, far)} ${p(-h, far - d * r)}L${p(-h, near + d * r)}Q${p(-h, near)} ${p(r - h, near)}Z"
    return ProfilePin(px, top, path)
}
