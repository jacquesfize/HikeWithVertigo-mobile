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
}
