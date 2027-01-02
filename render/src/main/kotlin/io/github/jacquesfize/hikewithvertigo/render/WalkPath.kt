package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.HeightAt
import io.github.jacquesfize.hikewithvertigo.core.LEVEL_WIDTH
import io.github.jacquesfize.hikewithvertigo.core.TrackSample
import io.github.jacquesfize.hikewithvertigo.core.fillGaps
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val EYE_HEIGHT = 1.7
/** Metres between two path points. */
private const val STEP = 1.0
private const val HEADING_REACH = 12

/** Heading in radians, 0 = north, clockwise. Pitch follows the slope of the path, up positive. */
internal class WalkPose(val x: Double, val y: Double, val eye: Double, val heading: Double, val pitch: Double)

/** Weighted average over +-radius; the window shrinks at the ends so they stay in place. */
internal fun gaussian(values: DoubleArray, radius: Int): DoubleArray {
    val weights = DoubleArray(radius + 1) { k -> (k.toDouble() / radius).let { exp(-2 * it * it) } }
    return DoubleArray(values.size) { i ->
        var sum = values[i]
        var total = 1.0
        for (k in 1..minOf(radius, i, values.size - 1 - i)) {
            sum += weights[k] * (values[i - k] + values[i + k])
            total += 2 * weights[k]
        }
        sum / total
    }
}

/** Smooth curve that never goes below the input. */
internal fun smoothAbove(values: DoubleArray, radius: Int): DoubleArray {
    val base = gaussian(values, radius)
    // Averaging local maxima of the leftovers over the same radius cannot fall below any of them
    val highest = DoubleArray(values.size) { i ->
        (max(0, i - radius)..min(values.size - 1, i + radius)).maxOf { values[it] - base[it] }
    }
    val cover = gaussian(highest, radius)
    return DoubleArray(values.size) { base[it] + cover[it] }
}

/** The trail goes on from sample [i] in this direction: neither its end nor a gap in the recording. */
internal fun goesOn(samples: List<TrackSample>, i: Int, direction: Int) = samples.getOrNull(i + direction)?.segment == samples[i].segment

internal fun Bounds.holds(s: TrackSample) = s.x in minX..maxX && s.y in minY..maxY

/** First and last samples that can be reached from [start] without leaving the area. */
internal fun walkReach(samples: List<TrackSample>, start: Int, area: Bounds): IntRange {
    var first = start
    var last = start
    while (goesOn(samples, first, -1) && area.holds(samples[first - 1])) first--
    while (goesOn(samples, last, 1) && area.holds(samples[last + 1])) last++
    return first..last
}

/** Smoothed path on the ground, one point per metre, and the eyes above it. */
internal class WalkPath(
    /** Its first and last samples. */
    val first: Int, val last: Int,
    /** Stretch covered by the detailed terrain, metres along the trail. */
    val from: Double, val to: Double,
    val xs: DoubleArray, val ys: DoubleArray,
    /** Sample each point belongs to. */
    val owner: IntArray,
    private val eyes: DoubleArray, private val headings: DoubleArray, private val pitches: DoubleArray,
) {
    /** Sample of the trail at this distance, metres. */
    fun sampleAt(dist: Double) = owner[(((dist - from) / (to - from)).coerceIn(0.0, 1.0) * (xs.size - 1)).roundToInt()]

    /** Pose at this distance along the trail, in metres. */
    fun at(dist: Double): WalkPose {
        val p = ((dist - from) / (to - from)).coerceIn(0.0, 1.0) * (xs.size - 1)
        val a = min(floor(p).toInt(), xs.size - 2)
        fun mix(v: DoubleArray) = v[a] + (v[a + 1] - v[a]) * (p - a)
        return WalkPose(mix(xs), mix(ys), mix(eyes) + EYE_HEIGHT, mix(headings), mix(pitches))
    }
}

/** Eye-level path along the stretch of trail around sample [start] that lies inside the area. */
internal fun buildWalkPath(samples: List<TrackSample>, start: Int, area: Bounds, ground: HeightAt): WalkPath? {
    val reach = walkReach(samples, start, area)
    val (first, last) = reach.first to reach.last
    val from = samples[first].dist
    val span = samples[last].dist - from
    if (!(span > 0)) return null

    val count = max(2, (span / STEP).roundToInt() + 1)
    val roughX = DoubleArray(count)
    val roughY = DoubleArray(count)
    val fallback = DoubleArray(count)
    val owner = IntArray(count)
    var i = first
    for (k in 0 until count) {
        val d = from + span * k / (count - 1)
        while (i < last - 1 && samples[i + 1].dist < d) i++
        val a = samples[i]
        val b = samples[i + 1]
        val t = ((d - a.dist) / (b.dist - a.dist).let { if (it == 0.0) 1.0 else it }).coerceIn(0.0, 1.0)
        roughX[k] = a.x + (b.x - a.x) * t
        roughY[k] = a.y + (b.y - a.y) * t
        fallback[k] = a.ele + (b.ele - a.ele) * t
        owner[k] = i
    }
    val xs = gaussian(roughX, 8)
    val ys = gaussian(roughY, 8)
    // One unknown height would spread to its neighbours, and the camera would be nowhere
    val heights = fillGaps(DoubleArray(count) { k -> ground.at(xs[k], ys[k]).let { if (it.isNaN()) fallback[k] else it } })
    if (heights[0].isNaN()) return null
    val eyes = smoothAbove(heights, 8)

    // Both look ahead, then are smoothed. Heading is an unwrapped angle.
    val headings = DoubleArray(count)
    val pitches = DoubleArray(count)
    for (k in 0 until count) {
        val a = max(0, min(k, count - 1 - HEADING_REACH))
        val b = min(count - 1, a + HEADING_REACH)
        val angle = atan2(xs[b] - xs[a], ys[b] - ys[a])
        pitches[k] = atan2(eyes[b] - eyes[a], (b - a).toDouble()) * 0.75
        val before = if (k > 0) headings[k - 1] else angle
        headings[k] = before + shortTurn(angle - before)
    }
    return WalkPath(first, last, from, samples[last].dist, xs, ys, owner, eyes, gaussian(headings, 12), gaussian(pitches, 12))
}

/** The same angle between -pi and pi. */
internal fun shortTurn(angle: Double) = atan2(sin(angle), cos(angle))

/** Coloured band lying on the ground, wider where the level is higher. The colour numbers of its corners are levels. */
internal fun buildPathBand(path: WalkPath, levels: IntArray?, ground: HeightAt, origin: Vec3): MeshData {
    val mesh = MeshBuilder(origin)
    val points = path.xs.size
    // Left edge, middle or right edge at point k, for a side of 1, 0 or -1; the direction comes from its neighbours so quads join up
    fun edge(k: Int, half: Double, side: Int): Vec3 {
        val a = max(0, k - 1)
        val b = min(points - 1, k + 1)
        val dx = path.xs[b] - path.xs[a]
        val dy = path.ys[b] - path.ys[a]
        val length = hypot(dx, dy).let { if (it > 0) it else 1.0 }
        val x = path.xs[k] - dy / length * half * side
        val y = path.ys[k] + dx / length * half * side
        return toWorld(x, y, ground.at(x, y) + 0.08)
    }
    val up = Vec3(0.0, 1.0, 0.0)
    for (k in 0 until points - 1) {
        val sample = path.owner[k]
        val level = if (levels == null) 0 else min(levels.getOrElse(sample) { 0 }, levels.getOrElse(sample + 1) { 0 })
        val half = 0.16 * LEVEL_WIDTH[level]
        // With a middle, the band follows a rounded crest instead of cutting through it
        val rows = listOf(k, k + 1).map { row -> listOf(1, 0, -1).map { edge(row, half, it) } }
        if (rows.flatten().any { it.y.isNaN() }) continue
        val (here, next) = rows.map { row -> row.map { mesh.vertex(it, up, level) } }
        for (i in 0..1) {
            mesh.triangle(here[i], here[i + 1], next[i])
            mesh.triangle(next[i], here[i + 1], next[i + 1])
        }
    }
    return mesh.build()
}
