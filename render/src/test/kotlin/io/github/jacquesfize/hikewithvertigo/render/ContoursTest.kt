package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.HeightAt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Ported from web/src/three/contours.test.ts. */
class ContoursTest {
    /** A plain slope rising to the north, 1 m every 2 m, seen from the south. */
    private val slope = HeightAt { _, y -> 1000 + y / 2 }
    private fun look(distance: Double, trail: List<ScreenPoint> = emptyList(), ground: HeightAt = slope): List<ContourSpot> {
        val camera = Camera(Vec3(0.0, 1000 + distance * 0.7, distance * 0.7), Vec3(0.0, 1000.0, 0.0), 1000.0, 700.0, far = 20_000.0)
        return findContourSpots(camera, distance * 4, ground, trail)
    }

    @Test fun `writes the altitude of the line it stands on`() {
        val spots = look(1500.0)
        assertTrue(spots.size > 3)
        for (s in spots) {
            assertEquals(s.level.toDouble(), slope.under(s.position), 0.5)
            assertEquals(s.level.toDouble(), slope.under(s.along), 0.5)
        }
    }

    @Test fun `writes every 50 m from afar and every 10 m up close`() {
        assertTrue(look(3000.0).all { it.level % 50 == 0 })
        val near = look(200.0)
        assertTrue(near.all { it.level % 10 == 0 } && near.any { it.level % 50 != 0 })
    }

    @Test fun `writes nothing on flat or unknown ground, nor over the trail`() {
        assertEquals(0, look(1500.0) { _, _ -> 1003.0 }.size)
        assertEquals(0, look(1500.0) { _, _ -> Double.NaN }.size)
        val trail = List(5000) { ScreenPoint(it % 100 * 10.0, it / 100 * 14.0, 1.0, true) }
        assertEquals(0, look(1500.0, trail).size)
    }
}
