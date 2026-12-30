package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.assertTrue

/* Invented tracks and terrain for tests, as in web/src/core/testing.ts. */
val ORIGIN = LonLat(5.85, 45.3)

fun track(points: List<Point>, segment: Int = 0, from: Double = 0.0): List<TrackSample> {
    var dist = from
    return points.mapIndexed { i, p ->
        if (i > 0) dist += hypot(p.x - points[i - 1].x, p.y - points[i - 1].y)
        val place = toLonLat(p.x, p.y, ORIGIN)
        TrackSample(p.x, p.y, place.lon, place.lat, ele = 0.0, dist = dist, segment = segment)
    }
}

/** Walks north along x. */
fun north(n: Int = 50, x: Double = 0.0) = track(List(n) { Point(x, it * 10.0) })

fun trekOn(samples: List<TrackSample>, terrain: HeightAt): TrekAnalysis {
    val (metrics, heights) = computeMetrics(samples) { terrain }.let { it.metrics to it.heights }
    return TrekAnalysis(null, ORIGIN, trackBounds(samples), samples, metrics, trackStats(samples, heights), TerrainSource.IGN, true)
}

fun TrekAnalysis.changed(change: (Int, PointMetrics) -> PointMetrics) = copy(metrics = metrics.mapIndexed(change))

fun assertNear(expected: Double, actual: Double, within: Double, what: String = "") =
    assertTrue(expected == actual || (expected.isNaN() && actual.isNaN()) || abs(expected - actual) <= within, "$what: expected $expected, got $actual")
