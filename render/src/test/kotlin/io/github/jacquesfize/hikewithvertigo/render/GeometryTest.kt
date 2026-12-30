package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.Equipment
import io.github.jacquesfize.hikewithvertigo.core.HeightAt
import io.github.jacquesfize.hikewithvertigo.core.HeightGrid
import io.github.jacquesfize.hikewithvertigo.core.Side
import io.github.jacquesfize.hikewithvertigo.core.TerrainSource
import io.github.jacquesfize.hikewithvertigo.core.TrackSample
import io.github.jacquesfize.hikewithvertigo.core.fixtureTrek
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ported from web/src/three/geometry.test.ts and bridges.test.ts, plus what is new here. */
class GeometryTest {
    /** Rises 1 m per metre to the north; row 0 is north. */
    private fun plane(vararg unknown: Int) = HeightGrid(
        Bounds(0.0, 0.0, 40.0, 40.0), 4, 4, FloatArray(16) { if (it in unknown) Float.NaN else 35f - it / 4 * 10 }, TerrainSource.IGN,
    )
    private fun near(expected: Double, actual: Double, by: Double = 0.01) = assertEquals(expected, actual, by)
    private val fixture = fixtureTrek()
    private val trek = fixture.first
    private val scored = fixture.second

    @Test fun `interpolates heights with north up`() {
        near(20.0, sampleHeight(plane(), 20.0, 20.0))
        near(30.0, sampleHeight(plane(), 12.0, 30.0))
        assertTrue(sampleHeight(plane(), 41.0, 20.0).isNaN())
        assertTrue(sampleHeight(plane(5), 15.0, 25.0).isNaN())
    }

    private fun MeshData.triangles() = (0 until indices.limit()).map(indices::get)

    @Test fun `leaves out triangles touching unknown heights`() {
        val mesh = buildTerrain(plane(5), skirt = true)
        assertFalse(5 in mesh.ground.triangles())
        // 18 triangles, less the 6 that meet at that corner
        assertEquals(12 * 3, mesh.ground.indices.limit())
        for (data in listOf(mesh.ground, mesh.wall!!)) for (v in 0 until data.vertices.limit() / MeshData.STRIDE) for (k in 0..2) {
            assertTrue(data.vertices.getFloat(v * MeshData.STRIDE + k * 4).isFinite())
        }
    }

    @Test fun `puts north at the smallest z and leans normals against the slope`() {
        val data = buildTerrain(plane()).ground
        // First vertex: north-west corner, half a cell inside, around the middle of the area
        assertEquals(listOf(-15f, 35f, -15f), (0..2).map { data.vertices.getFloat(it * 4) })
        val normal = (0..2).map { data.vertices.getShort(12 + it * 2) / 32767.0 }
        near(0.0, normal[0])
        near(0.707, normal[1])
        near(0.707, normal[2])
        // Every triangle faces up
        val t = data.triangles()
        for (i in t.indices step 3) {
            fun p(k: Int, axis: Int) = data.vertices.getFloat(t[i + k] * MeshData.STRIDE + axis * 4)
            val up = (p(1, 2) - p(0, 2)) * (p(2, 0) - p(0, 0)) - (p(1, 0) - p(0, 0)) * (p(2, 2) - p(0, 2))
            assertTrue(up > 0)
        }
    }

    @Test fun `opens the wall where the border is unknown`() {
        assertEquals(12 * 6, buildTerrain(plane(), skirt = true).wall!!.indices.limit())
        assertEquals(10 * 6, buildTerrain(plane(1), skirt = true).wall!!.indices.limit())
    }

    @Test fun `refuses a grid without any height`() {
        assertFailsWith<IllegalArgumentException> { buildTerrain(plane(*IntArray(16) { it })) }
    }

    @Test fun `passes under a finer terrain and leaves its area empty`() {
        val coarse = HeightGrid(Bounds(-100.0, -100.0, 100.0, 100.0), 20, 20, FloatArray(400) { 50f }, TerrainSource.IGN)
        val fine = HeightGrid(Bounds(-30.0, -30.0, 30.0, 30.0), 60, 60, FloatArray(3600) { 40f }, TerrainSource.IGN)
        val mesh = buildTerrain(coarse, around = fine).ground
        assertTrue(mesh.indices.limit() < 19 * 19 * 6)
        near(37.0, mesh.vertices.getFloat((9 * 20 + 9) * MeshData.STRIDE + 4).toDouble())
        near(50.0, mesh.vertices.getFloat(4).toDouble())
    }

    @Test fun `looks from the drop side`() {
        // The fixture walks east around sample 135 and drops on the right: south
        assertTrue(dropDirection(trek, scored.sections[0]) { _, _ -> 0.0 }.y < -0.5)
        assertTrue(dropDirection(trek, scored.sections[0].copy(side = Side.LEFT)) { _, _ -> Double.NaN }.y > 0.5)
        // A cliff straight ahead, to the east, turns the view towards it
        assertTrue(dropDirection(trek, scored.sections[0]) { x, _ -> -x }.x > 0.7)
    }

    @Test fun `frames every point and rises above an obstacle`() {
        val camera = Camera(Vec3(0.0, 0.0, 1.0), Vec3(0.0, 0.0, 0.0), 160.0, 100.0)
        val points = listOf(toWorld(-300.0, -50.0, 100.0), toWorld(300.0, 80.0, 160.0), toWorld(0.0, 0.0, 120.0))
        fun view(ground: HeightAt) = frameView(camera, points, points[2], Direction(0.0, -1.0), 20, 50.0, ground)
        val view = view { _, _ -> 0.0 }
        val placed = camera.copy(position = view.position, target = view.target)
        for (p in points) assertTrue(placed.project(p).seen)
        assertTrue(view { _, y -> if (y < -100 && y > -200) 230.0 else 0.0 }.position.y > view.position.y)
    }

    @Test fun `picks the section close to the finger only`() {
        val points = trek.samples.map { toWorld(it.x, it.y, it.ele) }
        val camera = Camera(points[135] + Vec3(0.0, 1500.0, 1500.0), points[135], 600.0, 600.0, far = 1e5)
        assertEquals("120-150", nearestSection(scored.sections, points, camera, 300.0, 308.0)?.id)
        assertNull(nearestSection(scored.sections, points, camera, 300.0, 400.0))
    }

    @Test fun `limits the box of a very long section around its worst point`() {
        val box = sectionArea(trek, scored.sections[0].copy(start = 0, end = 300, peak = 290)).bounds
        near(1000.0, box.maxX - box.minX)
        assertTrue(box.maxX > trek.samples[290].x)
    }

    // Trail

    @Test fun `never joins two segments of the recording`() {
        val cut = trek.samples.mapIndexed { i, s -> if (i < 100) s else s.copy(segment = 1) }
        val trail = buildTrail(cut, { _, _ -> 1500.0 }, 4.0)
        assertEquals(trail.starts[99], trail.starts[100])
        assertEquals(trail.starts.last() * 6, trail.pieces.limit())
        for (i in 0 until trail.starts.last()) for (k in intArrayOf(0, 2)) {
            assertTrue(abs(trail.pieces[i * 6 + k] - trail.pieces[i * 6 + 3 + k]) <= 4.01f)
        }
        // On the ground, just lifted from it
        near(1500.3, trail.pieces[1].toDouble())
    }

    @Test fun `stays finite where no height is known`() {
        val blind = trek.samples.map { it.copy(ele = Double.NaN) }
        val trail = buildTrail(blind, { _, _ -> Double.NaN }, 10.0)
        assertTrue((0 until trail.pieces.limit()).all { trail.pieces[it].isFinite() })
    }

    @Test fun `gives each piece the level of its harder end`() {
        // Samples 0-4, with a gap after sample 2
        val starts = intArrayOf(0, 2, 4, 4, 6, 6)
        val runs = levelRuns(starts, intArrayOf(0, 3, 0, 0, 1))
        assertEquals(listOf(Triple(0, 4, 3), Triple(4, 2, 1)), runs.map { Triple(it.first, it.count, it.level) })
        assertEquals(listOf(0 to 6), levelRuns(starts, null).map { it.first to it.count })
    }

    // Equipment and bridges

    private val north = List(31) { TrackSample(0.0, it * 10.0, 0.0, 0.0, 0.0, it * 10.0, 0) }
    /** A gully 20 m deep between y = 100 and 130, on a gentle slope. */
    private val gully = HeightAt { _, y -> y * 0.1 - if (y > 100 && y < 130) 20 else 0 }

    @Test fun `carries the trail straight from bank to bank`() {
        val surface = overBridges(gully, listOf(bridgeSpan(north, 11, 12)))
        for (y in listOf(90.0, 101.0, 115.0, 125.0, 129.0, 200.0)) near(y * 0.1, surface.at(0.0, y))
        near(-8.5, surface.at(20.0, 115.0))
    }

    @Test fun `still reaches a bank that is not loaded`() {
        val known = north.map { it.copy(ele = 40.0) }
        val surface = overBridges({ _, y -> if (y > 120) Double.NaN else 40.0 - if (y > 100) 20 else 0 }, listOf(bridgeSpan(known, 11, 12)))
        for (y in listOf(101.0, 115.0, 129.0)) near(40.0, surface.at(0.0, y))
    }

    @Test fun `gives a tiny bridge a visible length along the trail`() {
        assertEquals(Span(0.0, 50.0, Direction(0.0, 1.0), 10.0, 0.0, 0.0), bridgeSpan(north, 5, 5))
    }

    @Test fun `marks each piece of equipment once, stacked with its neighbours`() {
        val metrics = trek.metrics.mapIndexed { i, m ->
            m.copy(equipment = if (i in 141..150 && i != 145) listOf(Equipment.CABLE, Equipment.LADDER) else emptyList())
        }
        val marks = equipmentMarks(trek.samples, metrics)
        assertEquals(listOf(Equipment.LADDER to 0, Equipment.CABLE to 1), marks.map { it.kind to it.stack })
        assertEquals(1, marks.map { it.index }.distinct().size)
        assertNotNull(marks.first { it.start == 141 && it.end == 150 })
    }
}
