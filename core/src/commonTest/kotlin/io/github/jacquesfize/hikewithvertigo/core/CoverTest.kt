package io.github.jacquesfize.hikewithvertigo.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CoverTest {
    /** [height] from the Mercator place of a cell, relative to the origin of the tests. */
    private class Canopy(private val height: (Double, Double) -> Float) : HeightSource {
        val asked = mutableListOf<Bounds>()
        private val lock = Mutex()
        override suspend fun ignBlock(model: IgnModel, mercator: Bounds, width: Int, height: Int): FloatArray {
            assertEquals(IgnModel.CANOPY, model)
            lock.withLock { asked += mercator }
            val cell = (mercator.maxX - mercator.minX) / width
            return FloatArray(width * height) {
                height(mercator.minX + (it % width + 0.5) * cell - mercatorX(ORIGIN.lon), mercator.maxY - (it / width + 0.5) * cell - mercatorY(ORIGIN.lat))
            }
        }
        override suspend fun terrariumTile(z: Int, x: Int, y: Int): FloatArray? = error("not needed")
    }
    private fun all(cover: Cover) = CoverSource { _, _, _ -> ByteArray(256 * 256) { cover.ordinal.toByte() } }
    private val area = Bounds(-60.0, -60.0, 60.0, 60.0)
    /** Uneven, so that crowns have tops. */
    private val forest = { x: Double, y: Double -> (14 + 8 * sin(x / 2.3) * sin(y / 2.9)).toFloat() }

    private fun Plant.key() = listOf(kind, round(x * 100), round(y * 100), height)

    @Test fun showsOnlyTreesInTheWiderArea() = runTest {
        val wide = Bounds(-400.0, -400.0, 400.0, 400.0)
        fun inside(p: Plant) = p.x in -101.0..101.0 && p.y in -101.0..101.0
        val close = Bounds(-100.0, -100.0, 100.0, 100.0)
        for (cover in listOf(Cover.BARE, Cover.SHRUB)) {
            val low = loadPlants(Canopy(forest), all(cover), close, ORIGIN, emptyList(), 100_000, wide)
            assertTrue(low.isNotEmpty() && low.all(::inside))
        }
        assertTrue(loadPlants(Canopy(forest), all(Cover.CONIFER), close, ORIGIN, emptyList(), 100_000, wide).any { !inside(it) })
    }

    @Test fun readsTheColoursOfTheMap() {
        assertEquals(Cover.CONIFER, coverOf(0xFF126421.toInt()))
        // As published: off by one or two
        assertEquals(Cover.CONIFER, coverOf(0xFF116320.toInt()))
        assertEquals(Cover.BROADLEAF, coverOf(0xFF4B9028.toInt()))
        assertEquals(Cover.SHRUB, coverOf(0xFFB5C334.toInt()))
        assertEquals(Cover.BARE, coverOf(0xFFBDAE98.toInt()))
        assertEquals(Cover.OTHER, coverOf(0xFF8CD76A.toInt()), "grass")
        assertEquals(Cover.OTHER, coverOf(0xFF2F7B25.toInt()), "between two areas")
        assertEquals(Cover.OTHER, coverOf(0x00126421), "nothing there")
    }

    @Test fun takesTheHeightOfTheTreesThatStandThere() = runTest {
        val trees = loadPlants(Canopy(forest), all(Cover.CONIFER), area, ORIGIN, emptyList())
        assertTrue(trees.size in 50..2000, "${trees.size}")
        assertTrue(trees.all { it.kind == PlantKind.CONIFER && it.height in 6f..22f })
        assertTrue(trees.all { it.x in -62.0..62.0 && it.y in -62.0..62.0 })
        // The tops of the crowns, not the hollows between
        assertTrue(trees.map { it.height }.average() > 15)
    }

    @Test fun takesNoCliffForATree() = runTest {
        for (height in listOf(100f, -70f, 0.4f)) assertEquals(0, loadPlants(Canopy { _, _ -> height }, all(Cover.BROADLEAF), area, ORIGIN, emptyList()).size)
        // Nor what is high on bare ground
        assertTrue(loadPlants(Canopy(forest), all(Cover.BARE), area, ORIGIN, emptyList()).let { r -> r.isNotEmpty() && r.all { it.kind == PlantKind.ROCK && it.height < 1.2 } })
        assertEquals(0, loadPlants(Canopy(forest), all(Cover.OTHER), area, ORIGIN, emptyList()).size)
    }

    @Test fun usesUsualHeightsWhereTheSurveyIsMissing() = runTest {
        val trees = loadPlants(Canopy { _, _ -> Float.NaN }, all(Cover.BROADLEAF), area, ORIGIN, emptyList())
        assertTrue(trees.size > 100 && trees.all { it.height in 8f..16f })
    }

    @Test fun givesTheSamePlaceTheSameTrees() = runTest {
        for (cover in listOf(Cover.CONIFER, Cover.SHRUB, Cover.BARE)) {
            // Across the border of a block too
            fun inside(p: Plant) = p.x in -300.0..300.0 && p.y in -20.0..20.0
            val one = loadPlants(Canopy(forest), all(cover), Bounds(-400.0, -50.0, 400.0, 50.0), ORIGIN, emptyList(), 100_000).filter(::inside)
            val other = loadPlants(Canopy(forest), all(cover), Bounds(-310.0, -30.0, 333.0, 90.0), ORIGIN, emptyList(), 100_000).filter(::inside)
            assertTrue(one.isNotEmpty())
            assertEquals(one.map { it.key() }.toSet(), other.map { it.key() }.toSet())
        }
    }

    @Test fun leavesTheTrailFreeAndKeepsWhatIsNearIt() = runTest {
        val trail = north(30).map { it.copy(y = it.y - 150) }
        val trees = loadPlants(Canopy(forest), all(Cover.BROADLEAF), area, ORIGIN, trail)
        assertTrue(trees.all { abs(it.x) >= Plants.CLEAR && abs(it.x) >= it.width / 2 })
        val few = loadPlants(Canopy(forest), all(Cover.BROADLEAF), area, ORIGIN, trail, most = 40)
        assertEquals(40, few.size)
        assertTrue(few.maxOf { abs(it.x) } < trees.maxOf { abs(it.x) } / 2)
        // Two parts of a trail are not joined
        val apart = track(listOf(Point(0.0, -150.0))) + track(listOf(Point(0.0, 150.0)), segment = 1)
        assertTrue(loadPlants(Canopy(forest), all(Cover.BROADLEAF), area, ORIGIN, apart).size > trees.size)
    }

    @Test fun asksForWholeBlocksOnlyAndNotAboveTheTrees() = runTest {
        val heights = Canopy(forest)
        loadPlants(heights, all(Cover.CONIFER), area, ORIGIN, emptyList())
        val before = heights.asked.toSet()
        assertTrue(before.isNotEmpty())
        for (b in before) {
            val side = b.maxX - b.minX
            assertTrue(side > 700)
            for (v in listOf(b.minX, b.minY, b.maxX, b.maxY)) assertNear(round(v / side), v / side, 1e-9)
        }
        loadPlants(heights, all(Cover.CONIFER), Bounds(-50.0, -55.0, 58.0, 40.0), ORIGIN, emptyList())
        assertEquals(before, heights.asked.toSet())
        val none = Canopy(forest)
        loadPlants(none, all(Cover.BARE), area, ORIGIN, emptyList())
        assertEquals(0, none.asked.size)
        // Saving asks for everything
        val tiles = mutableListOf<Int>()
        fetchPlants(none, area, ORIGIN) { z, _, _ -> tiles += z }
        assertEquals(before, none.asked.toSet())
        assertTrue(tiles.isNotEmpty() && tiles.all { it == Plants.COVER_ZOOM })
    }

    @Test fun knowsNothingOutsideFranceAndTellsFaults() = runTest {
        assertEquals(0, loadPlants(Canopy(forest), { _, _, _ -> null }, area, ORIGIN, emptyList()).size)
        assertFailsWith<IllegalStateException> { loadPlants(Canopy(forest), { _, _, _ -> error("down") }, area, ORIGIN, emptyList()) }
    }
}
