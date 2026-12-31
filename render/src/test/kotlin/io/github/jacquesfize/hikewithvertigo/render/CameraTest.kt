package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.Bounds
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CameraTest {
    private val area = Bounds(-5000.0, -5000.0, 5000.0, 5000.0)
    private fun near(expected: Double, actual: Double, by: Double = 1e-6) = assertEquals(expected, actual, by)
    /** From the south, looking down at 45 degrees. */
    private fun camera(offsetY: Double = 0.0, offsetX: Double = 0.0) = Camera(Vec3(0.0, 1000.0, 1000.0), Vec3(0.0, 0.0, 0.0), 400.0, 800.0, offsetY, offsetX)

    private fun orbit(animated: Boolean = false, height: (Double, Double) -> Double = { _, _ -> 0.0 }) = Orbit { animated }.apply {
        setArea(area, height, 80.0)
        resize(400.0, 800.0, 0.0)
        show({ View(Vec3(0.0, 0.0, 0.0), Vec3(0.0, 1000.0, 1000.0)) }, smooth = false)
    }
    private fun Orbit.groundAt(x: Double, y: Double) = assertNotNull(hitGround(camera.position, camera.ray(x, y), 1e4, { _, _ -> 0.0 }, 2000))

    @Test fun `shows north up and east on the right`() {
        val c = camera()
        near(200.0, c.project(c.target).x)
        near(400.0, c.project(c.target).y)
        assertTrue(c.project(toWorld(100.0, 0.0, 0.0)).x > 200)
        assertTrue(c.project(toWorld(0.0, 100.0, 0.0)).y < 400)
        assertFalse(c.project(toWorld(0.0, -5000.0, 0.0)).seen)
    }

    @Test fun `centres the view beside the buttons`() = near(170.0, camera(offsetX = 30.0).let { it.project(it.target).x })
    @Test fun `centres the view between the panels`() = near(300.0, camera(offsetY = 100.0).let { it.project(it.target).y })

    @Test fun `finds the ray of a projected point, and agrees with the matrices of the graphics card`() {
        val c = camera(offsetY = 60.0, offsetX = 30.0)
        val point = Vec3(120.0, 40.0, -300.0)
        val p = c.project(point)
        val ray = c.ray(p.x, p.y)
        near(1.0, ray dot (point - c.position).normalized())

        val origin = Vec3(50.0, 0.0, -20.0)
        fun multiply(m: FloatArray, v: DoubleArray) = DoubleArray(4) { r -> (0..3).sumOf { m[it * 4 + r] * v[it] } }
        val local = point - origin
        val clip = multiply(c.projectionMatrix(), multiply(c.viewMatrix(origin), doubleArrayOf(local.x, local.y, local.z, 1.0)))
        near(p.x, (clip[0] / clip[3] + 1) / 2 * c.width, 0.01)
        near(p.y, (1 - clip[1] / clip[3]) / 2 * c.height, 0.01)
    }

    @Test fun `presses on the zoom button add up, even before the view has settled`() {
        for (animated in listOf(false, true)) {
            val o = orbit(animated)
            val before = o.camera.distance
            o.zoom(2.0)
            o.update(0.1)
            o.zoom(2.0)
            repeat(20) { o.update(0.1) }
            near(before / 4, o.camera.distance, 1.0)
            near(0.0, o.camera.target.length, 1.0)
            repeat(20) { o.zoom(2.0) }
            repeat(20) { o.update(0.1) }
            near(80.0, o.camera.distance, 1.0)
        }
    }

    @Test fun `looks straight down with north up, then from the side again`() {
        val o = orbit()
        o.grab(200.0, 400.0)
        o.drag(200.0, 400.0, 200.0, 400.0, turn = 1.0)
        val distance = o.camera.distance
        o.flatten(true, reframe = true)
        val back = (o.camera.position - o.camera.target).normalized()
        assertTrue(back.y > 0.999)
        near(0.0, atan2(back.x, back.z), 1e-3)
        near(distance, o.camera.distance, 1.0)
        o.flatten(false, reframe = true)
        assertTrue((o.camera.position - o.camera.target).normalized().y in 0.6..0.8)
    }

    @Test fun `the compass turns north up and keeps the place`() {
        val o = orbit()
        o.grab(200.0, 400.0)
        o.drag(200.0, 400.0, 200.0, 400.0, turn = 2.0)
        val target = o.camera.target
        o.faceNorth()
        near(0.0, o.camera.position.x - o.camera.target.x, 1.0)
        assertTrue(o.camera.position.z > o.camera.target.z)
        near(0.0, (o.camera.target - target).length, 1.0)
    }

    @Test fun `the ground follows one finger`() {
        val o = orbit()
        val held = o.groundAt(150.0, 500.0)
        o.grab(150.0, 500.0)
        o.drag(150.0, 500.0, 260.0, 420.0)
        val p = o.camera.project(held)
        near(260.0, p.x, 0.5)
        near(420.0, p.y, 0.5)
    }

    @Test fun `the ground follows two fingers that spread and turn`() {
        val o = orbit()
        val held = o.groundAt(250.0, 300.0)
        o.grab(250.0, 300.0)
        val before = o.camera.distance
        o.drag(250.0, 300.0, 240.0, 330.0, zoom = 2.0, turn = 0.4)
        near(before / 2, o.camera.distance, 1.0)
        val p = o.camera.project(held)
        near(240.0, p.x, 0.5)
        near(330.0, p.y, 0.5)
        // Clockwise fingers turn the map clockwise: north goes to the right
        assertTrue(o.camera.project(held + Vec3(0.0, 0.0, -50.0)).x > p.x)
    }

    @Test fun `never goes under the ground, whatever the gesture`() {
        val ground = { x: Double, y: Double -> if (hypot(x, y - 200) < 400) 600.0 else 0.0 }
        val o = orbit(height = ground)
        o.grab(200.0, 400.0)
        repeat(200) {
            o.tilt(0.05)
            o.drag(200.0, 400.0, 203.0, 395.0, zoom = 1.04, turn = 0.1)
            val c = o.camera
            assertTrue(c.position.y >= ground(c.position.x, -c.position.z) + 2.99)
            assertTrue(c.position.x.isFinite() && c.target.x in area.minX..area.maxX)
        }
    }

    @Test fun `keeps its distance limits`() {
        val o = orbit()
        o.grab(200.0, 400.0)
        repeat(50) { o.drag(200.0, 400.0, 200.0, 400.0, zoom = 1.5) }
        near(80.0, o.camera.distance, 1.0)
        repeat(50) { o.drag(200.0, 400.0, 200.0, 400.0, zoom = 0.5) }
        near(40_000.0, o.camera.distance, 1.0)
    }

    @Test fun `moves smoothly, or jumps when animations are off`() {
        val view = { View(Vec3(500.0, 0.0, 0.0), Vec3(500.0, 300.0, 300.0)) }
        val calm = orbit(animated = true).apply { show(view, smooth = true) }
        near(0.0, calm.camera.target.x)
        var frames = 1
        while (calm.update(1 / 60.0)) frames++
        assertTrue(frames in 80..90)
        near(500.0, calm.camera.target.x)
        assertFalse(calm.update(1 / 60.0))

        val still = orbit().apply { show(view, smooth = true) }
        near(500.0, still.camera.target.x)
        assertFalse(still.update(1 / 60.0))
    }

    @Test fun `keeps the framed view when the size changes, until the person moves`() {
        val o = orbit()
        var asked = 0
        o.show({ asked++; View(Vec3(0.0, 0.0, 0.0), Vec3(0.0, 500.0, 500.0)) }, smooth = false)
        o.resize(800.0, 400.0, 0.0)
        assertEquals(2, asked)
        o.grab(100.0, 100.0)
        o.resize(400.0, 800.0, 0.0)
        assertEquals(2, asked)
    }

    @Test fun `slides a little after a flick, then rests`() {
        val o = orbit(animated = true)
        o.grab(200.0, 400.0)
        o.fling(200.0, 400.0, 800.0, 0.0)
        var frames = 0
        while (o.update(1 / 60.0)) frames++
        assertTrue(frames in 10..60, "$frames")
        assertTrue(o.camera.target.x < -50)
        val still = orbit()
        still.fling(200.0, 400.0, 800.0, 0.0)
        assertFalse(still.update(1 / 60.0))
    }

    @Test fun `zooms on the place tapped twice`() {
        val o = orbit()
        val place = o.groundAt(300.0, 300.0)
        o.zoomTo(300.0, 300.0, 2.0)
        near(300.0, o.camera.project(place).x, 0.5)
        near(300.0, o.camera.project(place).y, 0.5)
        near(1414.2 / 2, o.camera.distance, 1.0)
    }

    @Test fun `tilts between straight down and nearly level`() {
        val o = orbit()
        fun angle() = (o.camera.position - o.camera.target).let { atan2(hypot(it.x, it.z), it.y) * 180 / PI }
        o.tilt(-3.0)
        near(2.0, angle(), 0.01)
        assertTrue(o.camera.project(toWorld(0.0, 100.0, 0.0)).y < 400)
        o.tilt(3.0)
        assertTrue(angle() in 80.0..86.01)
    }
}
