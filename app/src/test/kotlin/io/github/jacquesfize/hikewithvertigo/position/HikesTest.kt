package io.github.jacquesfize.hikewithvertigo.position

import io.github.jacquesfize.hikewithvertigo.core.HikePlan
import io.github.jacquesfize.hikewithvertigo.core.fixtureTrek
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HikesTest {
    private val trek = fixtureTrek()
    private val samples = trek.first.samples

    @Test fun aHikeSurvivesTheEndOfTheApp() {
        // Heights are unknown outside the terrain, and must not make the file unreadable
        val hike = Hike(HikePlan("Fixture", trek.first.origin, samples.map { it.copy(ele = Double.NaN) }, trek.second.sections), 200.0)
        val back = readHike(writeHike(hike))!!
        assertEquals(hike, back)
        assertNull(readHike("{\"plan\":"))
        assertNull(readHike("{}"))
    }

    @Test fun knowsTheSameTrailAnalysedAgain() {
        assertTrue(sameTrail(samples, samples.map { it.copy(ele = 0.0, lon = it.lon + 1e-13) }))
        assertFalse(sameTrail(samples, samples.dropLast(1)))
        assertFalse(sameTrail(samples, samples.reversed()))
    }

    @Test fun saysDistancesInSteps() {
        assertEquals(listOf(10.0, 100.0, 250.0, 1200.0), listOf(1.0, 97.0, 260.0, 1234.0).map(::roundDistance))
    }
}
