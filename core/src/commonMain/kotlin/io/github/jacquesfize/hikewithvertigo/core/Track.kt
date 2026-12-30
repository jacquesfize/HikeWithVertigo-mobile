package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Points closer than this are GPS jitter while standing still, metres. */
private const val JITTER = 2.0
/** Corners sharper than this are real switchbacks: smoothing leaves them alone, degrees. */
private const val CORNER = 50.0
/** Climbs smaller than this are treated as height noise, metres. */
private const val HYSTERESIS = 5.0

fun gpxOrigin(gpx: ParsedGpx): LonLat {
    var minLon = Double.POSITIVE_INFINITY
    var maxLon = Double.NEGATIVE_INFINITY
    var minLat = Double.POSITIVE_INFINITY
    var maxLat = Double.NEGATIVE_INFINITY
    for (s in gpx.segments) for (p in s) {
        minLon = min(minLon, p.lon)
        maxLon = max(maxLon, p.lon)
        minLat = min(minLat, p.lat)
        maxLat = max(maxLat, p.lat)
    }
    return LonLat(lon = (minLon + maxLon) / 2, lat = (minLat + maxLat) / 2)
}

/** Fills unknown heights from known neighbours; stays NaN when nothing is known. */
fun fillGaps(values: DoubleArray): DoubleArray {
    val out = values.copyOf()
    var last = -1
    for (i in out.indices) {
        if (!out[i].isFinite()) continue
        for (j in last + 1..<i) {
            out[j] = if (last < 0) out[i] else out[last] + ((out[i] - out[last]) * (j - last)) / (i - last)
        }
        last = i
    }
    if (last >= 0) for (j in last + 1..<out.size) out[j] = out[last]
    return out
}

private class LinePoint(val x: Double, val y: Double, val ele: Double, val d: Double)

private fun smoothLine(line: List<LinePoint>): List<Point> = line.mapIndexed { i, p ->
    val a = line.getOrNull(i - 1)
    val b = line.getOrNull(i + 1)
    if (a == null || b == null) return@mapIndexed Point(p.x, p.y)
    var turn = abs(atan2(b.y - p.y, b.x - p.x) - atan2(p.y - a.y, p.x - a.x))
    if (turn > PI) turn = 2 * PI - turn
    if (turn > (CORNER * PI) / 180) Point(p.x, p.y)
    else Point((a.x + 2 * p.x + b.x) / 4, (a.y + 2 * p.y + b.y) / 4)
}

private fun resample(points: List<GpxPoint>, origin: LonLat): List<LinePoint> {
    val line = mutableListOf<Point>()
    val known = mutableListOf<Double>()
    for (point in points) {
        val p = toLocal(point.lon, point.lat, origin)
        val q = line.lastOrNull()
        if (q != null && !(hypot(p.x - q.x, p.y - q.y) >= JITTER)) continue
        line += p
        known += point.ele ?: Double.NaN
    }
    if (line.size < 2) return emptyList()
    val ele = fillGaps(known.toDoubleArray())
    val at = DoubleArray(line.size)
    for (i in 1..<line.size) at[i] = at[i - 1] + hypot(line[i].x - line[i - 1].x, line[i].y - line[i - 1].y)
    val length = at.last()
    // Both ends stay exact, so the step is adjusted slightly
    val count = max(1, (length / Analysis.STEP).roundToInt())
    var j = 1
    return List(count + 1) { i ->
        val d = (length * i) / count
        while (j < line.size - 1 && at[j] < d) j++
        val a = line[j - 1]
        val b = line[j]
        val t = min(1.0, max(0.0, (d - at[j - 1]) / (at[j] - at[j - 1])))
        LinePoint(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, ele[j - 1] + (ele[j] - ele[j - 1]) * t, d)
    }
}

/** One sample every ~10 m. Heights come from the GPX (NaN if absent) until terrain replaces them. */
fun buildTrack(gpx: ParsedGpx, origin: LonLat): List<TrackSample> {
    val samples = mutableListOf<TrackSample>()
    var walked = 0.0
    var segment = 0
    for (points in gpx.segments) {
        val line = resample(points, origin)
        if (line.isEmpty()) continue
        smoothLine(line).forEachIndexed { i, (x, y) ->
            val place = toLonLat(x, y, origin)
            samples += TrackSample(x, y, place.lon, place.lat, ele = line[i].ele, dist = walked + line[i].d, segment = segment)
        }
        walked += line.last().d
        segment++
    }
    return samples
}

/** Contains nothing: grows with the first point added to it. */
private val NOWHERE = Bounds(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY)

internal fun Bounds.with(s: TrackSample) = Bounds(min(minX, s.x), min(minY, s.y), max(maxX, s.x), max(maxY, s.y))

fun trackBounds(samples: List<TrackSample>): Bounds = samples.fold(NOWHERE) { b, s -> b.with(s) }

/** Inclusive sample indexes of each GPX segment. */
fun segmentRanges(samples: List<TrackSample>): List<IntRange> {
    val ranges = mutableListOf<IntRange>()
    var start = 0
    for (i in samples.indices) {
        if (i + 1 < samples.size && samples[i + 1].segment == samples[i].segment) continue
        ranges += start..i
        start = i + 1
    }
    return ranges
}

/** [heights] may be steadier than the samples' own (see [computeMetrics]); used for climbs only. */
fun trackStats(samples: List<TrackSample>, heights: DoubleArray = DoubleArray(samples.size) { samples[it].ele }): TrekStats {
    var ascent = 0.0
    var descent = 0.0
    var minEle = Double.POSITIVE_INFINITY
    var maxEle = Double.NEGATIVE_INFINITY
    for (s in samples) {
        minEle = min(minEle, s.ele)
        maxEle = max(maxEle, s.ele)
    }
    for (range in segmentRanges(samples)) {
        // Height only counts once it has moved clearly away from the last turning point
        var low = heights[range.first]
        var high = low
        var direction = 0
        for (i in range.first + 1..range.last) {
            val h = heights[i]
            if (direction >= 0 && h > high) {
                if (direction > 0) ascent += h - high
                high = h
            }
            if (direction <= 0 && h < low) {
                if (direction < 0) descent += low - h
                low = h
            }
            if (direction >= 0 && high - h >= HYSTERESIS) {
                direction = -1
                descent += high - h
                low = h
            } else if (direction <= 0 && h - low >= HYSTERESIS) {
                direction = 1
                ascent += h - low
                high = h
            }
        }
    }
    return TrekStats(samples.lastOrNull()?.dist ?: 0.0, ascent, descent, minEle, maxEle)
}

/** Walking direction around a sample, as a unit vector (x east, y north). */
fun headingAt(samples: List<TrackSample>, index: Int, radius: Int = 3): Point {
    val segment = samples[index].segment
    var a = index
    var b = index
    while (a > 0 && index - a < radius && samples[a - 1].segment == segment) a--
    while (b < samples.size - 1 && b - index < radius && samples[b + 1].segment == segment) b++
    val dx = samples[b].x - samples[a].x
    val dy = samples[b].y - samples[a].y
    val length = hypot(dx, dy)
    return if (length > 0.01) Point(dx / length, dy / length) else Point(0.0, 1.0)
}
