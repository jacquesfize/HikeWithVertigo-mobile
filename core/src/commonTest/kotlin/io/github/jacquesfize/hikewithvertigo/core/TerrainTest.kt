package io.github.jacquesfize.hikewithvertigo.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.round
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

private const val BASE = 650_000

/** Heights equal to a tenth of the Mercator x of each cell, relative to a round number. */
private open class FakeSource : HeightSource {
    val asked = mutableListOf<Pair<IgnModel, Bounds>>()
    private val lock = Mutex()

    override suspend fun ignBlock(model: IgnModel, mercator: Bounds, width: Int, height: Int): FloatArray {
        val index = lock.withLock { asked.apply { add(model to mercator) }.size }
        return block(index, model, mercator, width, height)
    }
    open fun block(index: Int, model: IgnModel, m: Bounds, width: Int, height: Int) =
        FloatArray(width * height) { ((m.minX + (it % width + 0.5) * ((m.maxX - m.minX) / width) - BASE) / 10).toFloat() }
    override suspend fun terrariumTile(z: Int, x: Int, y: Int): FloatArray? = null
}

class TerrainTest {
    private val nan = Float.NaN
    private val k = cos((ORIGIN.lat * PI) / 180)

    @Test fun readsLittleEndianHeights() {
        val bytes = listOf(500f, -9999f).flatMap { v -> List(4) { (v.toRawBits() ushr (8 * it)).toByte() } }.toByteArray()
        val out = decodeBil(bytes, 2)
        assertEquals(500f, out[0])
        assertTrue(out[1].isNaN())
        assertFailsWith<IllegalStateException> { decodeBil(bytes, 3) }
    }

    @Test fun readsWorldTiles() {
        val out = decodeTerrarium(intArrayOf(0xFF85DC80.toInt(), 0x0085DC80, 0xFF000000.toInt()))
        assertEquals(1500.5f, out[0])
        assertTrue(out[1].isNaN() && out[2].isNaN())
    }

    @Test fun turnsTheStaircaseOfRepeatedValuesIntoAnEvenSlope() {
        val size = 60
        // 1 m cells repeating a 5 m source that climbs 1 m per metre eastwards
        val data = FloatArray(size * size) { (it % size / 5 * 5).toFloat() }
        val out = removeSteps(data, size, size, 1.0)
        for (i in 30 * size + 11..<30 * size + 50) assertNear(1.0, (out[i] - out[i - 1]).toDouble(), 0.05)
        assertSame(data, removeSteps(data, size, size, 15.0))
    }

    @Test fun averagesFinerCellsAndSkipsUnknownOnes() =
        assertEquals(listOf(4f, 8f), shrink(floatArrayOf(1f, 3f, nan, 7f, 5f, 7f, nan, 9f), 2, 1, 2).toList())

    @Test fun dropsCellsTouchingUnknownGround() {
        val out = trimBorder(FloatArray(25) { if (it == 0) nan else 100f }, 5, 5)
        assertEquals(listOf(0, 1, 5, 6), out.indices.filter { out[it].isNaN() })
    }

    @Test fun asksForTheSameFixedBlocksWhereverTheTrailIsInsideThem() = runTest {
        val source = FakeSource()
        loadLattice(source, Bounds(0.0, 0.0, 90.0, 90.0), ORIGIN, 2.0)
        val block = 512 * latticeCell(2 / k)
        assertTrue(block * k > 900)
        for ((_, b) in source.asked) for (v in listOf(b.minX, b.minY, b.maxX, b.maxY)) assertNear(round(v / block), v / block, 1e-9)
        // A slightly different trail in the same place reveals nothing new
        val before = source.asked.toSet()
        loadLattice(source, Bounds(7.0, 3.0, 80.0, 85.0), ORIGIN, 2.0)
        assertEquals(before, source.asked.toSet())
    }

    @Test fun asksTheOlderModelOnlyWhereLidarHasGaps() = runTest {
        val source = object : FakeSource() {
            // The first LiDAR block is empty, the others are complete
            override fun block(index: Int, model: IgnModel, m: Bounds, width: Int, height: Int) =
                FloatArray(width * height) { if (model == IgnModel.LIDAR && index == 1) Float.NaN else 500f }
        }
        val grid = loadLattice(source, Bounds(-1500.0, -1500.0, 1500.0, 1500.0), LonLat(2.5, 45.0), 20.0)
        assertTrue(grid.data.all { abs(it - 500) < 0.01 })
        // The empty block, and at most its neighbours, whose border cells are not trusted
        assertTrue(source.asked.count { it.first == IgnModel.RGE } in 1..4)
        assertEquals(0.0, grid.patched)
    }

    @Test fun placesHeightsCorrectlyAcrossBlockBordersToo() = runTest {
        val bounds = Bounds(-900.0, -40.0, 900.0, 40.0)
        val grid = loadGrid(FakeSource(), bounds, ORIGIN, 4.0)
        fun expected(x: Double) = (mercatorX(ORIGIN.lon) + x / k - BASE) / 10
        for (c in listOf(0, 100, 225, 449)) assertNear(expected(-900 + (c + 0.5) * 4), grid.data[5 * grid.width + c].toDouble(), 0.05)
        val at = gridSampler(loadLattice(FakeSource(), bounds, ORIGIN, 4.0))
        for (x in listOf(-899.0, -300.0, 0.0, 411.0, 899.0)) assertNear(expected(x), at.at(x, 12.0), 0.05)
    }

    /** World terrain with the same heights; fine tiles are missing, as in many places. */
    private class World(private val finest: Int) : HeightSource {
        override suspend fun ignBlock(model: IgnModel, mercator: Bounds, width: Int, height: Int): FloatArray = error("down")
        override suspend fun terrariumTile(z: Int, x: Int, y: Int): FloatArray? {
            if (z > finest) return null
            val size = 2 * PI * 6378137 / 256 / (1 shl z)
            return FloatArray(256 * 256) { (((x * 256 + it % 256 + 0.5) * size - PI * 6378137 - BASE) / 10).toFloat() }
        }
    }

    @Test fun usesWorldTerrainWhenIgnIsDown() = runTest {
        for (finest in listOf(15, 13)) {
            val grid = loadLattice(World(finest), Bounds(-200.0, -200.0, 200.0, 200.0), ORIGIN, 4.0)
            assertEquals(TerrainSource.TERRARIUM, grid.source)
            assertEquals(1.0, grid.patched)
            val at = gridSampler(grid)
            // A coarser tile is copied, not smoothed: off by up to its own cell
            val within = if (finest == 15) 0.02 else 2.0
            for (x in listOf(-150.0, 0.0, 150.0)) assertNear((mercatorX(ORIGIN.lon) + x / k - BASE) / 10, at.at(x, 0.0), within)
        }
    }

    @Test fun failsWhenNothingIsKnownOrTheAreaIsTooLarge() = runTest {
        assertFailsWith<IllegalStateException> { loadLattice(World(-1), Bounds(0.0, 0.0, 90.0, 90.0), ORIGIN, 2.0) }
        assertFailsWith<IllegalStateException> { loadLattice(FakeSource(), Bounds(0.0, 0.0, 1e6, 1e6), ORIGIN, 1.0) }
        assertFailsWith<IllegalStateException> { loadLattice(FakeSource(), trackBounds(emptyList()), ORIGIN, 1.0) }
    }

    @Test fun treatsARequestThatTimesOutAsAFailure() = runTest {
        val slow = object : HeightSource {
            override suspend fun ignBlock(model: IgnModel, mercator: Bounds, width: Int, height: Int): FloatArray =
                withTimeout(1) { awaitCancellation() }
            override suspend fun terrariumTile(z: Int, x: Int, y: Int): FloatArray? = withTimeout(1) { awaitCancellation() }
        }
        assertFailsWith<IllegalStateException> { loadLattice(slow, Bounds(0.0, 0.0, 90.0, 90.0), ORIGIN, 4.0) }
            .let { assertTrue(it !is CancellationException) }
    }

    @Test fun stopsWhenCancelled() = runTest {
        val started = CompletableDeferred<Unit>()
        var stopped = false
        val endless = object : HeightSource {
            override suspend fun ignBlock(model: IgnModel, mercator: Bounds, width: Int, height: Int): FloatArray {
                started.complete(Unit)
                try {
                    awaitCancellation()
                } catch (e: CancellationException) {
                    stopped = true
                    throw e
                }
            }
            override suspend fun terrariumTile(z: Int, x: Int, y: Int): FloatArray? = error("must not go on")
        }
        var finished = false
        val job = launch {
            loadLattice(endless, Bounds(0.0, 0.0, 90.0, 90.0), ORIGIN, 4.0)
            finished = true
        }
        started.await()
        job.cancelAndJoin()
        assertTrue(stopped && !finished)
    }
}

class PipelineTest {
    private val gpx = ParsedGpx("T", listOf(north(400).map { GpxPoint(it.lon, it.lat) }))
    private fun even(bounds: Bounds, patched: Double = 0.0) = HeightGrid(bounds, 2, 2, FloatArray(4) { 500f }, TerrainSource.IGN, patched)

    @Test fun coversTheTrailWithSmallOverlappingAreas() {
        val samples = track(List(2500) { Point(it * 7.0, it * 7.0) })
        val chunks = terrainChunks(samples)
        assertTrue(chunks.size < 70)
        for (c in chunks) {
            assertTrue(c.bounds.maxX - c.bounds.minX <= 400)
            for (i in c.start..c.end) {
                assertTrue(samples[i].x - 40 >= c.bounds.minX && samples[i].y + 40 <= c.bounds.maxY)
            }
        }
        assertEquals(samples.indices.toList(), chunks.flatMap { it.start..it.end })
    }

    @Test fun continuesWithoutOpenStreetMapAndReportsMixedTerrain() = runTest {
        val first = terrainChunks(buildTrack(gpx, gpxOrigin(gpx)))[0].bounds
        val seen = mutableListOf<AnalysisProgress>()
        for (osm in listOf(OsmSource { null }, OsmSource { error("down") })) {
            seen.clear()
            val trek = runAnalysis(gpx, GridLoader { b, _, _ -> even(b, if (b == first) 1.0 else 0.0) }, osm) { seen += it }
            assertEquals(false, trek.osmAvailable)
            assertEquals(TerrainSource.MIXED, trek.terrain)
            assertEquals(0.0, trek.stats.ascent)
            assertNear(500.0, trek.stats.minEle, 0.005)
            assertEquals(trek.samples.size, trek.metrics.size)
            assertEquals(AnalysisProgress(AnalysisStep.METRICS, 1.0), seen.last())
            val terrain = seen.filter { it.step == AnalysisStep.TERRAIN }.map { it.ratio }
            assertEquals(terrain.sorted(), terrain)
            assertEquals(1.0, terrain.last())
        }
    }

    @Test fun carriesTheTrailOverAFootbridgeAndThroughATunnel() = runTest {
        val origin = gpxOrigin(gpx)
        val samples = buildTrack(gpx, origin)
        fun way(from: Double, to: Double, vararg tags: Pair<String, String>) = OsmElement(
            "way", from.toLong(), mapOf("highway" to "path") + tags,
            geometry = listOf(from, to).map { y -> toLonLat(0.0, y, origin).let { OsmPoint(it.lat, it.lon) } },
        )
        val osm = OsmSource {
            listOf(way(-2100.0, 0.0), way(0.0, 100.0, "bridge" to "yes"), way(100.0, 500.0), way(500.0, 700.0, "tunnel" to "yes"), way(700.0, 2100.0))
        }
        // A gorge under the bridge, a mountain above the tunnel
        val grid = GridLoader { b, _, _ ->
            val height = 200
            HeightGrid(b, 1, height, FloatArray(height) {
                val y = b.maxY - (it + 0.5) / height * (b.maxY - b.minY)
                if (y in 5.0..95.0) 460f else if (y in 510.0..690.0) 800f else 500f
            }, TerrainSource.IGN)
        }
        val trek = runAnalysis(gpx, grid, osm)
        assertTrue(trek.samples.all { abs(it.ele - 500) < 1 })
        val middle = samples.indexOfFirst { it.y > 50 }
        assertEquals(listOf(Equipment.BRIDGE), trek.metrics[middle].equipment)
        assertNear(40.0, trek.metrics[middle].dropLeft, 1.0)
    }

    @Test fun rejectsWithoutAnyTerrain() = runTest {
        val e = assertFailsWith<IllegalStateException> { runAnalysis(gpx, GridLoader { _, _, _ -> error("down") }, { null }) }
        assertEquals("down", e.message)
    }
}
