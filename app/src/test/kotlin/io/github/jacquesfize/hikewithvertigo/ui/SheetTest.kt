package io.github.jacquesfize.hikewithvertigo.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class SheetTest {
    private fun pull(vararg moves: Float) = Pull(12f).apply { moves.forEach(::add) }.opens

    @Test fun `one short swipe is enough`() {
        assertEquals(true, pull(-5f, -5f, -5f))
        assertEquals(false, pull(15f))
    }

    @Test fun `follows the finger that turns back`() {
        assertEquals(false, pull(-200f, 30f))
        assertEquals(true, pull(200f, -30f))
    }

    @Test fun `trembling changes nothing`() {
        assertEquals(null, pull(-8f, 9f, -10f, 5f))
        assertEquals(true, pull(-200f, 10f))
    }

    @Test fun `goes to the next stop`() {
        assertEquals(Stop.OPEN, stopAfter(0.1f, true, Stop.FOLDED))
        assertEquals(Stop.HIDDEN, stopAfter(-0.1f, false, Stop.FOLDED))
        assertEquals(Stop.FOLDED, stopAfter(-0.9f, true, Stop.HIDDEN))
        assertEquals(Stop.FOLDED, stopAfter(0.9f, false, Stop.OPEN))
        assertEquals(Stop.HIDDEN, stopAfter(-0.9f, null, Stop.HIDDEN))
    }

    @Test fun `a long swipe goes one stop only`() {
        fun swiped(from: Stop, dy: Float) = SheetState(from, 1f).run {
            travel = 500f
            hiding = 60f
            repeat(100) { drag(dy / 100) }
            position
        }
        assertEquals(0f, swiped(Stop.OPEN, 900f))
        assertEquals(-1f, swiped(Stop.FOLDED, 900f))
        assertEquals(0f, swiped(Stop.HIDDEN, -900f))
        assertEquals(1f, swiped(Stop.FOLDED, -900f))
    }
}
