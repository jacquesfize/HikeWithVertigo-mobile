package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

private const val DEG = 180 / PI

private class Ray(degrees: Double) {
    val along = sin(degrees / DEG)
    val across = cos(degrees / DEG)
}

/** Directions looked at on each side, degrees away from straight sideways. */
private val FAN = listOf(-40.0, -15.0, 0.0, 15.0, 40.0).map(::Ray)
/** Ground rising this much hides whatever lies behind it, metres. */
private const val WALL = 3.0
/** Slope a walkable path can have between two samples before its position looks wrong. */
private const val WALKABLE = 0.7

private val UNKNOWN = HeightAt { _, _ -> Double.NaN }

/** Bilinear between cell centres. NaN if unknown. */
fun gridSampler(grid: HeightGrid): HeightAt {
    val bounds = grid.bounds
    val width = grid.width
    val height = grid.height
    val data = grid.data
    val sx = width / (bounds.maxX - bounds.minX)
    val sy = height / (bounds.maxY - bounds.minY)
    return HeightAt { x, y ->
        if (!(x >= bounds.minX && x <= bounds.maxX && y >= bounds.minY && y <= bounds.maxY)) return@HeightAt Double.NaN
        val cx = min(width - 1.0, max(0.0, (x - bounds.minX) * sx - 0.5))
        val cy = min(height - 1.0, max(0.0, (bounds.maxY - y) * sy - 0.5))
        val x0 = cx.toInt()
        val y0 = cy.toInt()
        val tx = cx - x0
        val ty = cy - y0
        var sum = 0.0
        var weight = 0.0
        for (corner in 0..3) {
            val right = corner and 1
            val below = corner shr 1
            val w = (if (right == 0) 1 - tx else tx) * (if (below == 0) 1 - ty else ty)
            val h = data[min(height - 1, y0 + below) * width + min(width - 1, x0 + right)].toDouble()
            if (w > 0 && h.isFinite()) {
                sum += h * w
                weight += w
            }
        }
        if (weight >= 0.5) sum / weight else Double.NaN
    }
}

/** Walking direction as a unit vector, steadied over ~40 m and never across segments. */
fun headings(samples: List<TrackSample>): List<Point> {
    val out = ArrayList<Point>(samples.size)
    for (range in segmentRanges(samples)) {
        val start = range.first
        val end = range.last
        for (i in range) {
            var x = 0.0
            var y = 0.0
            for (reach in 1..2) {
                val weight = 3 - reach
                val a = samples[max(start, i - reach)]
                val b = samples[min(end, i + reach)]
                val l = hypot(b.x - a.x, b.y - a.y).let { if (it > 0) it else 1.0 }
                x += ((b.x - a.x) / l) * weight
                y += ((b.y - a.y) / l) * weight
            }
            var l = hypot(x, y)
            if (l < 0.2) {
                // Hairpin: both ends cancel out, so use the way in
                val a = samples[max(start, i - 1)]
                val b = samples[if (i > start) i else min(end, i + 1)]
                x = b.x - a.x
                y = b.y - a.y
                l = hypot(x, y)
            }
            out += if (l > 0) Point(x / l, y / l) else Point(1.0, 0.0)
        }
    }
    return out
}

/** Possible GPS shifts: a 4 m lattice within the GPS error. The first one is "no shift". */
private val SHIFTS: List<Point> = buildList {
    add(Point(0.0, 0.0))
    val step = Analysis.GPS_ERROR / 2
    for (x in -2..2) for (y in -2..2) if ((x != 0 || y != 0) && x * x + y * y <= 4) add(Point(x * step, y * step))
}

private class Placed(val x: Double, val y: Double, val h: Double)

private fun square(v: Double) = v * v

/**
 * Next to a cliff a few metres of GPS error put the track in mid-air or on top of the
 * wall. Nobody walks up and down a cliff every 10 m, so this looks for the smallest,
 * steadiest shift (within the GPS error) that makes the height profile walkable. Taking the
 * worst height around each point instead would turn a wall above the path into a void.
 */
private fun placeOnTerrain(samples: List<TrackSample>, heightAt: (Int) -> HeightAt): MutableList<Placed> {
    val n = SHIFTS.size
    val placed = ArrayList<Placed>(samples.size)
    val shiftCost = DoubleArray(n) { 0.3 * square(hypot(SHIFTS[it].x, SHIFTS[it].y) / Analysis.GPS_ERROR) }
    val changeCost = Array(n) { a ->
        DoubleArray(n) { b -> 0.8 * square(hypot(SHIFTS[a].x - SHIFTS[b].x, SHIFTS[a].y - SHIFTS[b].y) / Analysis.GPS_ERROR) }
    }
    for (range in segmentRanges(samples)) {
        val start = range.first
        val count = range.last - start + 1
        val heights = DoubleArray(count * n)
        val from = ByteArray(count * n)
        var cost = shiftCost.copyOf()
        for (k in 0..<count) {
            val s = samples[start + k]
            val at = heightAt(start + k)
            for (j in 0..<n) heights[k * n + j] = at.at(s.x + SHIFTS[j].x, s.y + SHIFTS[j].y)
            if (k == 0) continue
            val step = max(1.0, s.dist - samples[start + k - 1].dist)
            val next = DoubleArray(n)
            for (j in 0..<n) {
                var best = Double.POSITIVE_INFINITY
                for (i in 0..<n) {
                    val rise = abs(heights[k * n + j] - heights[(k - 1) * n + i]) / step
                    val c = cost[i] + changeCost[i][j] + (if (rise > WALKABLE) rise - WALKABLE else 0.0)
                    if (c < best) {
                        best = c
                        from[k * n + j] = i.toByte()
                    }
                }
                // Unknown ground must not look attractive just because it has no slope
                next[j] = best + shiftCost[j] + (if (heights[k * n + j].isNaN()) 1 else 0)
            }
            cost = next
        }
        var j = 0
        for (i in 1..<n) if (cost[i] < cost[j]) j = i
        val path = IntArray(count)
        for (k in count - 1 downTo 0) {
            path[k] = j
            j = from[k * n + j].toInt()
        }
        path.forEachIndexed { k, shift ->
            val s = samples[start + k]
            placed += Placed(s.x + SHIFTS[shift].x, s.y + SHIFTS[shift].y, heights[k * n + shift])
        }
    }
    return placed
}

/** Best-fit slope of the height over ~60 m, as a ratio. */
private fun gradients(samples: List<TrackSample>, heights: DoubleArray): DoubleArray {
    val out = DoubleArray(samples.size)
    for (range in segmentRanges(samples)) {
        for (i in range) {
            var n = 0
            var sd = 0.0
            var sh = 0.0
            var sdd = 0.0
            var sdh = 0.0
            for (j in max(range.first, i - 3)..min(range.last, i + 3)) {
                val h = heights[j]
                if (!h.isFinite()) continue
                val d = samples[j].dist - samples[i].dist
                n++
                sd += d
                sh += h
                sdd += d * d
                sdh += d * h
            }
            val spread = n * sdd - sd * sd
            out[i] = if (n > 1 && spread > 0) (n * sdh - sd * sh) / spread else 0.0
        }
    }
    return out
}

private class SideView(val drop: Double, val slope: Double, val edge: Double)

private val NO_VIEW = SideView(0.0, 0.0, Analysis.REACH)

private const val STEP = Analysis.CELL
private val STEPS = (Analysis.REACH / STEP).roundToInt()
private val WINDOW = (Analysis.SLOPE_WINDOW / STEP).roundToInt()
private val EDGE = tan(Analysis.EDGE_SLOPE / DEG)

/** [side] is 1 for the left, -1 for the right. */
private fun lookSideways(at: HeightAt, p: Placed, heading: Point, side: Int, gradient: Double): SideView {
    val drops = DoubleArray(FAN.size)
    val slopes = DoubleArray(FAN.size)
    val edges = DoubleArray(FAN.size)
    val line = DoubleArray(STEPS + 1)
    FAN.forEachIndexed { r, ray ->
        val dx = heading.x * ray.along - heading.y * ray.across * side
        val dy = heading.y * ray.along + heading.x * ray.across * side
        // The path's own descent is not a void beside it
        val own = max(-1.0, min(0.0, gradient * ray.along))
        var drop = 0.0
        var slope = 0.0
        var edge = Analysis.REACH
        line.fill(Double.NaN)
        for (k in 0..STEPS) {
            val d = k * STEP
            val h = if (k == 0) p.h else at.at(p.x + dx * d, p.y + dy * d)
            if (!h.isFinite()) continue
            val rel = h - p.h - own * d
            if (rel > WALL) break
            line[k] = rel
            if (-rel > drop) drop = -rel
            val before = if (k >= WINDOW) line[k - WINDOW] else Double.NaN
            // Coming back down from a bump to path level is not a drop
            if (rel >= 0 || !before.isFinite()) continue
            val fall = (before - rel) / Analysis.SLOPE_WINDOW
            if (fall > slope) slope = fall
            if (fall >= EDGE && edge == Analysis.REACH) {
                edge = d - Analysis.SLOPE_WINDOW
                // The window reaches ahead: move to where the ground actually breaks
                for (j in k - WINDOW..<k) {
                    if (line[j] - line[j + 1] >= EDGE * STEP) {
                        edge = j * STEP
                        break
                    }
                }
            }
        }
        drops[r] = drop
        slopes[r] = slope
        edges[r] = edge
    }
    // Two directions must agree, so a single bad cell cannot create a cliff
    drops.sort()
    slopes.sort()
    edges.sort()
    val second = FAN.size - 2
    return SideView(drops[second], atan(slopes[second]) * DEG, edges[1])
}

class MetricsResult(
    val metrics: List<PointMetrics>,
    /** Height of the path at each sample, steadier than the raw terrain beside cliffs. */
    val heights: DoubleArray,
)

/**
 * Pure. `heightAt(i)` gives the terrain around sample i. Unknown terrain yields no drop.
 * In a tunnel the terrain is the mountain above, so its heights are interpolated instead.
 * On a footbridge it is the gap below: the path goes straight from bank to bank, and the void is
 * measured from there.
 */
fun computeMetrics(
    samples: List<TrackSample>,
    inTunnel: (Int) -> Boolean = { false },
    onBridge: (Int) -> Boolean = { false },
    heightAt: (Int) -> HeightAt,
): MetricsResult {
    // The gap under a bridge says nothing about where the path is
    val placed = placeOnTerrain(samples) { if (onBridge(it)) UNKNOWN else heightAt(it) }
    val ahead = headings(samples)
    val heights = DoubleArray(samples.size) { i ->
        if (inTunnel(i) || onBridge(i)) Double.NaN else if (placed[i].h.isFinite()) placed[i].h else samples[i].ele
    }
    for (range in segmentRanges(samples)) fillGaps(heights.copyOfRange(range.first, range.last + 1)).copyInto(heights, range.first)
    samples.forEachIndexed { i, s ->
        if (!onBridge(i)) return@forEachIndexed
        // Short bridges are matched to the nearest sample, which may stand on higher ground
        val h = heightAt(i).at(s.x, s.y)
        if (h > heights[i]) heights[i] = h
        placed[i] = Placed(s.x, s.y, heights[i])
    }
    val slope = gradients(samples, heights)
    val metrics = samples.indices.map { i ->
        val p = placed[i]
        val valid = p.h.isFinite() && !inTunnel(i)
        val left = if (valid) lookSideways(heightAt(i), p, ahead[i], 1, slope[i]) else NO_VIEW
        val right = if (valid) lookSideways(heightAt(i), p, ahead[i], -1, slope[i]) else NO_VIEW
        PointMetrics(
            dropLeft = left.drop, dropRight = right.drop,
            slopeLeft = left.slope, slopeRight = right.slope,
            edgeLeft = left.edge, edgeRight = right.edge,
            gradient = atan(slope[i]) * DEG,
        )
    }
    return MetricsResult(metrics, heights)
}
