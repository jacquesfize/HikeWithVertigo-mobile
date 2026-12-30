package io.github.jacquesfize.hikewithvertigo.ui

import io.github.jacquesfize.hikewithvertigo.core.fixtureTrek
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Shapes of the profile. Ported from web/src/components/profile.test.ts. */
class ProfileTest {
    private val samples = fixtureTrek().first.samples

    @Test fun neverJoinsTwoSegments() {
        val split = samples.mapIndexed { i, s -> s.copy(segment = if (i < 100) 0 else 1) }
        assertEquals(listOf(0..99, 100..300), strokes(split, 0, 300).map { it.first()..it.last() })
        // A point without height is left out, not drawn at zero
        assertEquals(listOf(listOf(0, 2)), strokes(samples.mapIndexed { i, s -> if (i == 1) s.copy(ele = Double.NaN) else s }, 0, 2))
    }

    private fun at(ele: (Int) -> Double) =
        pinAt(samples.mapIndexed { i, s -> s.copy(ele = ele(i)) }, 150, { (it / 5).toFloat() }, { it.toFloat() }, 24f, 104f)

    @Test fun pinsStandAboveTheCurveOrHangNearTheTop() {
        val above = at { 90.0 }!!
        assertTrue(above.top + PIN < 90 && !above.hangs)
        assertEquals(300f to 90f, above.x to above.tip)
        val below = at { 30.0 }!!
        assertTrue(below.hangs && below.top > 30 && below.top + PIN <= 104)
    }

    @Test fun pinsMoveAwayFromASlopeAndSkipUnknownHeights() {
        val slope = { i: Int -> 80.0 - (i - 150) * 2 }
        assertTrue(at(slope)!!.top + PIN < slope(154))
        assertNull(at { Double.NaN })
    }
}
