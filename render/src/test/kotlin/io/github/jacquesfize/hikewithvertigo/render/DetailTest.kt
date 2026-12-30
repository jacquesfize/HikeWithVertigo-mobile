package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.HeightGrid
import io.github.jacquesfize.hikewithvertigo.core.TerrainSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Ported from web/src/three/detail.test.ts. */
class DetailTest {
    private val area = Bounds(-5000.0, -5000.0, 5000.0, 5000.0)

    @Test fun `follows the ground at the centre of the screen, not a target hidden below it`() {
        val look = lookPoint(Camera(Vec3(0.0, 1000.0, 1000.0), Vec3(0.0, 0.0, 0.0), 130.0, 100.0)) { _, _ -> 500.0 }
        assertEquals(-500.0, look.y, 15.0)
        assertEquals(707.0, look.distance, 15.0)
    }

    @Test fun `stays inside the overview and gets smaller when zooming in`() {
        val far = detailBounds(Look(4900.0, 0.0, 2000.0), 1.3, area)
        assertEquals(5000.0, far.maxX)
        assertEquals(3120.0, far.maxX - far.minX, 0.01)
        val near = detailBounds(Look(0.0, 0.0, 300.0), 1.3, area)
        assertTrue(near.maxX - near.minX < 500)
    }

    @Test fun `reloads for real moves only`() {
        fun at(x: Double, distance: Double) = detailBounds(Look(x, 0.0, distance), 1.0, area)
        assertTrue(stillFits(at(0.0, 1000.0), at(100.0, 1100.0)))
        assertFalse(stillFits(at(0.0, 1000.0), at(600.0, 1000.0)))
        assertFalse(stillFits(at(0.0, 1000.0), at(0.0, 400.0)))
    }

    @Test fun `meets the coarse terrain at its border and keeps its own heights inside`() {
        val n = 50
        val data = FloatArray(n * n) { if (it == 5 * n) Float.NaN else 120f }
        val out = blendEdges(HeightGrid(Bounds(0.0, 0.0, 100.0, 100.0), n, n, data, TerrainSource.IGN)) { _, _ -> 100.0 }.data
        for (i in 0 until n) for (k in intArrayOf(i, i * n, (n - 1) * n + i, i * n + n - 1)) assertEquals(100f, out[k])
        assertEquals(120f, out[25 * n + 25])
    }
}
