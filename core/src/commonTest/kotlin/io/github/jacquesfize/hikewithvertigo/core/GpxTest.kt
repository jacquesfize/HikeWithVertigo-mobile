package io.github.jacquesfize.hikewithvertigo.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GpxTest {
    private fun line(n: Int, lat: Double = 45.0) = List(n) { GpxPoint(5.5, lat + it * 0.001) }
    private fun code(vararg segments: List<GpxPoint>) = assertFailsWith<GpxException> { checkGpx(null, segments.toList()) }.code
    private fun build(vararg segments: List<GpxPoint>) = checkGpx(null, segments.toList()).let { buildTrack(it, gpxOrigin(it)) }

    @Test fun dropsInvalidAndRepeatedPoints() {
        val nan = Double.NaN
        val bad = listOf(GpxPoint(5.0, nan), GpxPoint(nan, nan), GpxPoint(5.0, 95.0), GpxPoint(5.5, 44.999, nan), GpxPoint(5.5, 44.999))
        val kept = cleanPoints(bad + line(5))
        assertEquals(6, kept.size)
        assertEquals(null, kept[0].ele)
    }

    @Test fun givesACodeForEachFailure() {
        assertEquals(GpxErrorCode.EMPTY, code())
        assertEquals(GpxErrorCode.EMPTY, code(line(1)))
        assertEquals(GpxErrorCode.TOO_SHORT, code(listOf(GpxPoint(5.0, 45.0), GpxPoint(5.0, 45.0001))))
        assertEquals(GpxErrorCode.TOO_LONG, code(line(800)))
    }

    @Test fun refusesShortTracksThatSpanTheWorld() {
        // Across the date line: 200 m walked, 40,000 km once projected
        assertEquals(GpxErrorCode.TOO_LONG, code(listOf(GpxPoint(179.999, 45.0), GpxPoint(-179.999, 45.0))))
        // Two short walks on different continents
        assertEquals(
            GpxErrorCode.TOO_LONG,
            code(listOf(GpxPoint(5.0, 45.0), GpxPoint(5.0, 45.01)), listOf(GpxPoint(140.0, -30.0), GpxPoint(140.0, -30.01))),
        )
    }

    @Test fun acceptsStagesSeparatedByATransfer() {
        val gpx = checkGpx("A", listOf(line(10), line(1), listOf(GpxPoint(5.5, 45.5), GpxPoint(5.5, 45.51))))
        assertEquals("A", gpx.name)
        assertEquals(2, gpx.segments.size)
    }

    @Test fun neverBridgesSegmentsNorCountsTheGap() {
        val s = build(line(5), line(5, 45.1))
        val cut = s.indexOfFirst { it.segment == 1 }
        assertEquals(s[cut - 1].dist, s[cut].dist)
        assertTrue(s[cut].y - s[cut - 1].y > 9000)
        assertNear(2 * 444.8, s.last().dist, 5.0)
    }

    @Test fun samplesAboutEveryTenMetresAndKeepsSwitchbacks() {
        val s = build(List(8) { GpxPoint(5 + (it % 2) * 0.0005, 45 + it * 0.0001) })
        assertTrue(s.maxOf { it.x } - s.minOf { it.x } > 36)
        for (i in 1..<s.size) assertNear(10.0, s[i].dist - s[i - 1].dist, 0.5)
    }

    private fun climbs(heights: List<Double>) =
        trackStats(heights.mapIndexed { i, ele -> TrackSample(0.0, i * 10.0, 0.0, 0.0, ele, i * 10.0, 0) })

    @Test fun ignoresHeightNoise() {
        val s = climbs(List(200) { 100.0 + (it % 2) * 3 })
        assertEquals(0.0, s.ascent)
        assertEquals(0.0, s.descent)
    }

    @Test fun countsRealClimbs() {
        val s = climbs(List(50) { it * 2.0 + it % 2 } + List(50) { 98.0 - it })
        assertNear(99.0, s.ascent, 1.6)
        assertNear(50.0, s.descent, 1.6)
    }

    @Test fun fillsGapsFromKnownNeighbours() {
        val nan = Double.NaN
        assertEquals(listOf(1.0, 1.0, 2.0, 3.0, 3.0), fillGaps(doubleArrayOf(nan, 1.0, nan, 3.0, nan)).toList())
        assertTrue(fillGaps(doubleArrayOf(nan, nan)).all { it.isNaN() })
    }
}
