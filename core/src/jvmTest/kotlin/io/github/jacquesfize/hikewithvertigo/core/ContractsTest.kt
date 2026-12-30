package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ContractsTest {
    @Test fun readsTheRecordedAnalysis() {
        val trek = Golden.analysis
        assertEquals(312, trek.samples.size)
        assertEquals(trek.samples.size, trek.metrics.size)
        assertEquals(TerrainSource.IGN, trek.terrain)
        assertTrue(Golden.gpx.segments.isNotEmpty())
    }

    @Test fun convertsCoordinatesLikeTheWebApp() {
        val trek = Golden.analysis
        for (s in trek.samples) {
            val back = toLocal(s.lon, s.lat, trek.origin)
            assertTrue(abs(back.x - s.x) < 1e-6 && abs(back.y - s.y) < 1e-6)
            val p = toLonLat(s.x, s.y, trek.origin)
            assertEquals(s.lon, p.lon, 1e-12)
            assertEquals(s.lat, p.lat, 1e-12)
        }
    }

    @Test fun cropStaysInside() {
        val b = Bounds(0.0, 0.0, 100.0, 10.0).crop(Point(95.0, 5.0), 20.0)
        assertEquals(Bounds(80.0, 0.0, 100.0, 10.0), b)
    }
}
