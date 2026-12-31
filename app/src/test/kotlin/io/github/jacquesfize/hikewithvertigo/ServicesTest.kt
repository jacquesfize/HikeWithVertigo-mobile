package io.github.jacquesfize.hikewithvertigo

import kotlin.test.Test
import kotlin.test.assertEquals

class ServicesTest {
    @Test fun `heights kept in memory leave most of a small heap free`() {
        val mb = 1024L * 1024
        assertEquals(12 * mb, heightCacheBytes(48 * mb))
        assertEquals(48 * mb, heightCacheBytes(256 * mb))
    }
}
