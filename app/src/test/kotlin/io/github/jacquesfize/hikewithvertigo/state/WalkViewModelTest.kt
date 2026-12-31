package io.github.jacquesfize.hikewithvertigo.state

import io.github.jacquesfize.hikewithvertigo.core.fixtureTrek
import io.github.jacquesfize.hikewithvertigo.state.WalkViewModel.Phase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WalkViewModelTest {
    private val fixture = fixtureTrek()
    private val trek = OpenTrek(fixture.first, "trail.gpx", ByteArray(0))
    private val sections = fixture.second.sections

    @Test fun warnsOncePerVisit() {
        val walk = WalkViewModel()
        walk.open(trek, sections[0])
        assertEquals(Phase.ASKING, walk.phase)
        walk.close()
        // Refused: the warning comes back
        walk.open(trek, sections[0])
        assertEquals(Phase.ASKING, walk.phase)
        walk.start()
        walk.dist = 1300.0
        walk.close()
        walk.open(trek, sections[1])
        assertEquals(Phase.OPEN, walk.phase)
        assertNull(walk.dist)
    }

    @Test fun belongsToOneSectionOfOneHike() {
        val walk = WalkViewModel()
        assertFalse(walk.isFor(null, null))
        walk.open(trek, sections[0])
        assertTrue(walk.isFor(trek, sections[0].copy(level = 1)))
        assertFalse(walk.isFor(trek, sections[1]))
        assertFalse(walk.isFor(OpenTrek(fixture.first, "trail.gpx", ByteArray(0)), sections[0]))
        assertFalse(walk.isFor(trek, null))
        walk.close()
        assertFalse(walk.isFor(trek, sections[0]))
    }
}
