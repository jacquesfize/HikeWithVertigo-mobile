package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.Equipment
import io.github.jacquesfize.hikewithvertigo.core.HeightAt
import io.github.jacquesfize.hikewithvertigo.core.fixtureTrek
import io.github.jacquesfize.hikewithvertigo.core.pad
import io.github.jacquesfize.hikewithvertigo.core.stretchArea
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ported from the walk tests of web/src/three/geometry.test.ts and equipment.test.ts, plus what is new here. */
class WalkTest {
    private val everywhere = Bounds(-1e5, -1e5, 1e5, 1e5)
    private val fixture = fixtureTrek()
    private val trek = fixture.first
    private val samples = trek.samples
    private val flat = HeightAt { _, _ -> 1500.0 }
    private fun near(expected: Double, actual: Double, by: Double = 0.01) = assertEquals(expected, actual, by)

    // Path

    @Test fun `smooths without going under the ground`() {
        val rough = DoubleArray(200) { it * 0.5 + (if (it in 91..94) 6 else 0) + sin(it * 2.0) }
        smoothAbove(rough, 8).forEachIndexed { i, v -> assertTrue(v >= rough[i] - 1e-9) }
    }

    @Test fun `walks at eye height, facing the walking direction`() {
        val path = buildWalkPath(samples, 135, everywhere, flat)!!
        assertEquals(0.0 to 3000.0, path.from to path.to)
        val pose = path.at(1350.0)
        near(1500 + EYE_HEIGHT, pose.eye)
        // Eastwards
        assertTrue(sin(pose.heading) > 0.7)
    }

    @Test fun `reaches the end of the trail block after block, with room to load the next one`() {
        var at = 150
        var blocks = 0
        while (goesOn(samples, at, 1)) {
            assertTrue(blocks++ < 20)
            val reach = walkReach(samples, at, stretchArea(samples[at].x, samples[at].y).bounds.pad(-20.0))
            // The walker is up to 120 m behind the point the block is centred on
            assertTrue(samples[at].dist - samples[reach.first].dist > 120)
            assertTrue(reach.last > at)
            at = reach.last
        }
        assertEquals(samples.size - 1, at)
    }

    @Test fun `stops where the recording has a gap`() {
        val cut = samples.mapIndexed { i, s -> s.copy(segment = if (i < 100) 0 else 1) }
        assertEquals(100..300, walkReach(cut, 120, everywhere))
        assertFalse(goesOn(cut, 100, -1))
    }

    @Test fun `has a view even where some heights are unknown, and none without any`() {
        val blind = samples.map { it.copy(ele = Double.NaN) }
        val path = buildWalkPath(blind, 135, everywhere) { x, _ -> if (x in -200.0..-100.0) Double.NaN else 1500.0 }!!
        for (d in 0..3000 step 50) near(1500 + EYE_HEIGHT, path.at(d.toDouble()).eye)
        assertNull(buildWalkPath(blind, 135, everywhere) { _, _ -> Double.NaN })
        assertNull(buildWalkPath(samples.take(1), 0, everywhere, flat))
    }

    @Test fun `colours the band by level and leaves holes where nothing is known`() {
        val path = buildWalkPath(samples, 135, everywhere, flat)!!
        val origin = Vec3(0.0, 0.0, 0.0)
        val full = buildPathBand(path, fixture.second.levels, flat, origin)
        assertEquals(3000 * 12, full.indices.limit())
        val colors = (0 until full.vertices.limit() step MeshData.STRIDE).map { full.vertices.getShort(it + 18).toInt() }.toSet()
        assertEquals(setOf(0, 2, 4), colors)
        assertTrue(buildPathBand(path, null, { x, _ -> if (x < 0) Double.NaN else 1.0 }, origin).indices.limit() < 1600 * 12)
    }

    // Equipment

    @Test fun `makes a finite, coloured model of each kind that stands above the ground`() {
        for (kind in Equipment.entries) {
            val model = buildModel(kind)
            val points = (0 until model.count).map(model::position)
            assertTrue(points.all { it.length.isFinite() }, "$kind")
            assertTrue(points.maxOf { it.y } > 2, "$kind")
            assertTrue(points.maxOf { it.x } - points.minOf { it.x } <= 15, "$kind")
            val mesh = model.build()
            for (i in 0 until model.count) assertTrue(mesh.vertices.getShort(i * MeshData.STRIDE + 18) in MODEL_COLORS.indices)
        }
    }

    @Test fun `faces every surface outwards`() {
        val box = MeshBuilder().apply { box(Vec3(2.0, 4.0, 6.0), Vec3(0.0, 0.0, 0.0), 0) }.build().vertices
        for (i in 0 until box.limit() step MeshData.STRIDE) {
            val out = (0..2).sumOf { box.getFloat(i + it * 4).toDouble() * box.getShort(i + 12 + it * 2) }
            assertTrue(out > 0)
        }
    }

    private fun with(vararg at: Pair<IntRange, List<Equipment>>) =
        trek.copy(metrics = trek.metrics.mapIndexed { i, m -> m.copy(equipment = at.find { i in it.first }?.second.orEmpty()) })

    @Test fun `shows equipment from afar, at its real size up close`() {
        val hike = with(131..133 to listOf(Equipment.BRIDGE), 140..140 to listOf(Equipment.LADDER, Equipment.CABLE))
        val flat = HeightAt { _, _ -> 1500.0 }
        val models = buildModels(gearOf(hike)).map { (g, mesh) -> StandingModel(g, mesh, hike, flat) }
        assertEquals(listOf(listOf(Equipment.BRIDGE), listOf(Equipment.LADDER, Equipment.CABLE)), models.map { it.gear.signs })
        for (m in models) {
            fun seenFrom(away: Double): Pair<ModelLayer, Double> {
                val at = m.top(Camera(Vec3(0.0, 0.0, 1.0), Vec3(0.0, 0.0, 0.0), 400.0, 800.0))
                val camera = Camera(at + Vec3(0.0, away, away), at, 400.0, 800.0, far = 1e6)
                val layer = m.layer(camera)
                return layer to layer.axes[0].length * m.gear.length / camera.unit((camera.position - layer.position).length)
            }
            assertTrue(seenFrom(5000.0).second > MIN_MODEL * 0.99)
            for (axis in seenFrom(20.0).first.axes) assertEquals(1.0, axis.length, 1e-9)
        }
    }

    @Test fun `stands equipment beside the path, on the higher side`() {
        // Around sample 130 the trail goes east: the ground rises to the north
        val slope = HeightAt { _, y -> 1500 + y }
        val placed = placeEquipment(with(130..130 to listOf(Equipment.LADDER, Equipment.CABLE)), everywhere, slope, Vec3(0.0, 0.0, 0.0))
        assertEquals(listOf(Equipment.LADDER to 0, Equipment.CABLE to 1), placed.signs.map { it.kind to it.stack })
        val sign = placed.signs[0].position
        val s = samples[130]
        assertTrue(-sign.z > s.y)
        near(2.2, hypot(sign.x - s.x, -sign.z - s.y))
        // Nothing outside the block
        assertNull(placeEquipment(with(130..130 to listOf(Equipment.LADDER)), Bounds(500.0, -300.0, 900.0, 300.0), slope, Vec3(0.0, 0.0, 0.0)).mesh)
    }

    @Test fun `carries the walker over a bridge`() {
        val gully = HeightAt { x, _ -> if (x > -178 && x < -148) 1480.0 else 1500.0 }
        val placed = placeEquipment(with(131..133 to listOf(Equipment.BRIDGE)), everywhere, gully, Vec3(0.0, 0.0, 0.0))
        val path = buildWalkPath(samples, 132, everywhere, placed.surface)!!
        near(1500 + EYE_HEIGHT, path.at(1320.0).eye, 0.1)
        // The planks lie just under the feet
        val mesh = assertNotNull(placed.mesh)
        val around = (0 until mesh.count).map(mesh::position).filter { hypot(it.x - samples[132].x, -it.z - samples[132].y) < 1.2 }
        assertTrue(around.any { it.y in 1499.9..1500.0 })
    }

    // Walking

    private fun walker(at: Double, path: WalkPath = buildWalkPath(samples, 135, everywhere, flat)!!) = Walker().apply {
        leave(at)
        arrive(samples, path)
    }
    private fun Walker.go(seconds: Int) = repeat(seconds * 60) { advance(1 / 60.0) }

    @Test fun `walks to the goal and stops there`() {
        val w = walker(1200.0)
        w.playing = true
        w.goal = 1300.0
        w.go(60)
        assertEquals(1300.0, w.dist)
        assertFalse(w.playing)
        assertFalse(w.active)
    }

    @Test fun `stops at the end of the trail, but waits where only the terrain ends`() {
        val w = walker(2980.0)
        w.moving = 1
        w.go(20)
        assertEquals(3000.0, w.dist)
        assertTrue(w.atTrailEnd(1))
        assertEquals(0, w.moving)

        val part = buildWalkPath(samples, 135, Bounds(-400.0, -1000.0, 0.0, 1000.0), flat)!!
        val waiting = walker(part.to - 10, part)
        waiting.moving = 1
        waiting.go(10)
        assertEquals(part.to, waiting.dist)
        assertEquals(1, waiting.blocked())
        assertFalse(waiting.active)
        // The next block carries on from the same place
        val eye = waiting.camera(400.0, 800.0, 0.0, 1e4)!!.position
        waiting.switchTo(buildWalkPath(samples, part.last, everywhere) { _, _ -> 1500.3 }!!)
        near(0.0, (waiting.camera(400.0, 800.0, 0.0, 1e4)!!.position - eye).length, 1e-6)
        waiting.go(10)
        assertTrue(waiting.dist > part.to + 20)
        near(1500.3 + EYE_HEIGHT, waiting.camera(400.0, 800.0, 0.0, 1e4)!!.position.y, 0.02)
    }

    @Test fun `has no camera without a path`() {
        val w = Walker()
        w.leave(500.0)
        assertNull(w.camera(400.0, 800.0, 0.0, 1e4))
        assertFalse(w.advance(0.1))
        assertEquals(0, w.blocked())
        assertFalse(w.atTrailEnd(1))
    }

    @Test fun `looks along the trail, and to the side by hand`() {
        val w = walker(1350.0)
        fun gaze() = w.camera(400.0, 800.0, 0.0, 1e4)!!.let { it.target - it.position }
        assertTrue(gaze().x > 0.7)
        // To the right of east is south
        w.look(PI / 2, 0.0)
        assertTrue(gaze().z > 0.7)
    }

    @Test fun `turns the head as far on any screen, and further than up and down`() {
        val turns = listOf(400.0 to 800.0, 800.0 to 400.0).map { (width, height) ->
            var turned = 0.0 to 0.0
            Walker().turn(-400.0, 400.0, width, height) { right, up -> turned = right to up }
            turned
        }
        assertEquals(turns[0], turns[1])
        near(75.0, turns[0].first * 180 / PI)
        assertTrue(turns[0].second in 0.1..turns[0].first * 0.9)
    }

    @Test fun `goes on turning after a flick, then rests`() {
        fun turned(fps: Int, w: Walker = walker(1350.0)): Double {
            w.fling(2.0, 0.0)
            assertTrue(w.active)
            repeat(fps * 5) { w.advance(1.0 / fps) }
            assertFalse(w.active)
            return w.yaw
        }
        near(0.5, turned(60))
        // A slow phone turns as far
        near(turned(60), turned(20))
        val still = walker(1350.0)
        still.fling(2.0, 0.0)
        still.rest()
        assertFalse(still.active)
        // Animations switched off in the system
        val calm = Walker { false }
        calm.arrive(samples, buildWalkPath(samples, 135, everywhere, flat))
        calm.fling(2.0, 0.0)
        assertFalse(calm.active)
    }

    // Arrows

    @Test fun `lays one arrow each way, where a finger finds it`() {
        val w = walker(1350.0)
        for (yaw in listOf(0.0, 0.5)) {
            w.look(yaw, 0.0)
            val camera = w.camera(400.0, 800.0, 50.0, 1e4)!!
            fun arrows(open: List<Int>) = Arrows(camera, w.heading, w.heading + w.yaw, 100.0, open)
            val both = arrows(listOf(1, -1))
            // Above the controls, forward further up than backward
            val hits = (0..800 step 4).associateWith { y -> (0..400 step 4).map { both.at(it.toDouble(), y.toDouble()) }.toSet() }
            val forward = hits.filter { 1 in it.value }.keys
            val backward = hits.filter { -1 in it.value }.keys
            assertTrue(forward.average() < backward.average())
            assertTrue(backward.max() < 700)
            assertEquals(0, both.at(200.0, 100.0))
            assertEquals(4, both.shapes(1).size)
            assertTrue(both.shapes(0).all { s -> s.points.all { it in -1f..1f } })
            assertEquals(2, arrows(listOf(1)).shapes(0).size)
        }
    }
}
