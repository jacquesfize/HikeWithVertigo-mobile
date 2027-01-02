package io.github.jacquesfize.hikewithvertigo.render

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

class GrainTest {
    private val picture = grainPicture()
    private fun at(x: Int, y: Int) = picture.get(y * GRAIN_PIXELS + x).toInt() and 0xFF

    /** Otherwise the ground would change colour where the grain starts. */
    @Test fun leavesTheAverageColourAlone() {
        val all = List(GRAIN_PIXELS * GRAIN_PIXELS) { picture.get(it).toInt() and 0xFF }
        assertTrue(abs(all.average() - 128) < 1, "${all.average()}")
        assertTrue(all.min() < 40 && all.max() > 215)
    }

    @Test fun joinsAtItsBorders() {
        fun step(from: Int, to: Int) = (0 until GRAIN_PIXELS).sumOf { abs(at(from, it) - at(to, it)) + abs(at(it, from) - at(it, to)) }
        assertTrue(step(GRAIN_PIXELS - 1, 0) < 1.5 * step(100, 101))
    }
}
