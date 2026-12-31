package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.HeightAt
import io.github.jacquesfize.hikewithvertigo.core.longestSide
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

private const val STEEPEST = 2 * PI / 180
private const val LOWEST = 86 * PI / 180
/** The side view that follows a view from above. */
private const val SLANTED = 42 * PI / 180
/** Seconds for a move from one view to another. */
private const val MOVE = 1.4
/** The same for a button that changes the view a little. */
private const val STEP = 0.4
/** How fast the ground stops after a flick, per second. Light, as this is a map and not a toy. */
private const val FRICTION = 6.0
private const val SLOWEST = 25.0

/**
 * Camera turning around a point of the ground, kept above the terrain, with calm moves between views.
 * Screen positions are in the units of the camera size.
 */
internal class Orbit(private val animated: () -> Boolean) {
    /** Position around the target: distance, angle from the vertical, angle around it. */
    private class Around(val radius: Double, val phi: Double, val theta: Double) {
        fun offset() = Vec3(radius * sin(phi) * sin(theta), radius * cos(phi), radius * sin(phi) * cos(theta))
    }
    private class Move(val from: Around, val to: Around, val a: Vec3, val b: Vec3, val seconds: Double, var t: Double = 0.0)
    private class Fling(var x: Double, var y: Double, var vx: Double, var vy: Double)

    var camera = Camera(Vec3(0.0, 1000.0, 1000.0), Vec3(0.0, 0.0, 0.0), 1.0, 1.0)
        private set
    private var heightAt = HeightAt { _, _ -> Double.NaN }
    private var area: Bounds? = null
    var extent = 1000.0
        private set
    private var minDistance = 80.0
    private var move: Move? = null
    private var fling: Fling? = null
    /** Recomputed on resize until the person moves the camera. */
    private var currentView: (() -> View)? = null
    /** Height of the ground under the fingers: it follows them exactly. */
    private var grabbed = 0.0

    fun setArea(bounds: Bounds, ground: HeightAt, closest: Double) {
        area = bounds
        heightAt = ground
        extent = bounds.longestSide
        minDistance = closest
    }

    /** From the target to the camera, once the move under way has ended. */
    val offset get() = move?.to?.offset() ?: (camera.position - camera.target)

    fun show(view: () -> View, smooth: Boolean, seconds: Double = MOVE) {
        currentView = view
        fling = null
        move = null
        val next = view()
        if (smooth && animated()) {
            val from = around(camera.position - camera.target)
            val to = around(next.position - next.target)
            // Turn the short way round
            val turn = atan2(sin(to.theta - from.theta), cos(to.theta - from.theta))
            move = Move(from, Around(to.radius, to.phi, from.theta + turn), camera.target, next.target, seconds)
        } else {
            place(next.target, next.position)
        }
    }

    /** [ready] is false while no trail is loaded: views cannot be worked out, [settle] does it afterwards. */
    fun resize(width: Double, height: Double, offsetY: Double, offsetX: Double = 0.0, ready: Boolean = true) {
        camera = camera.copy(width = width, height = height, offsetY = offsetY, offsetX = offsetX)
        // A move under way must end on the view that suits the new size
        if (ready) currentView?.let { show(it, smooth = move != null) }
    }

    /** Stops the ground still sliding from the last flick. */
    fun stop() { fling = null }

    /** The person takes over: call when the fingers start to move, with the place they hold. */
    fun grab(x: Double, y: Double) {
        move = null
        fling = null
        currentView = null
        // After a long pan the target may be far above or below the ground in view. Moving it along the line of
        // sight changes nothing on screen, but zooming and turning then follow what the person looks at.
        val reach = camera.distance * 3
        hitGround(camera.position, camera.back * -1.0, reach, heightAt)?.let { camera = camera.copy(target = it) }
        grabbed = hitGround(camera.position, camera.ray(x, y), camera.distance * 4, heightAt)?.y ?: camera.target.y
    }

    /** The ground held at the first place comes to the second, while zooming (2 = twice closer) and turning (clockwise). */
    fun drag(x0: Double, y0: Double, x1: Double, y1: Double, zoom: Double = 1.0, turn: Double = 0.0) {
        val before = onGround(x0, y0)
        if (zoom != 1.0 || turn != 0.0) {
            val a = around(camera.position - camera.target)
            // Never pushed back by a limit it is already past
            val radius = (a.radius / zoom).coerceIn(min(minDistance, a.radius), max(extent * 4, a.radius))
            camera = camera.copy(position = camera.target + Around(radius, a.phi, a.theta + turn).offset())
        }
        val after = onGround(x1, y1)
        val shift = if (before != null && after != null) {
            before - after
        } else {
            // Above the horizon there is no ground to hold: the same pace as at the centre
            val unit = camera.unit(camera.distance)
            val ahead = Vec3(0.0, 1.0, 0.0) cross camera.right
            camera.right * ((x0 - x1) * unit) + ahead * ((y1 - y0) * unit)
        }
        // Near the horizon one pixel is worth kilometres
        val length = hypot(shift.x, shift.z)
        val k = min(1.0, camera.distance * 0.5 / max(length, 1e-9))
        val flat = Vec3(shift.x * k, 0.0, shift.z * k)
        place(camera.target + flat, camera.position + flat)
    }

    /** Lowers the camera towards the horizon, radians; negative raises it. */
    fun tilt(angle: Double) {
        val a = around(camera.position - camera.target)
        place(camera.target, camera.target + Around(a.radius, (a.phi + angle).coerceIn(STEEPEST, LOWEST), a.theta).offset())
    }

    /** The ground goes on sliding, at this speed per second. */
    fun fling(x: Double, y: Double, vx: Double, vy: Double) {
        if (animated() && hypot(vx, vy) > SLOWEST * 4) fling = Fling(x, y, vx, vy)
    }

    /** Comes closer to a place of the screen, which keeps its position. */
    fun zoomTo(x: Double, y: Double, zoom: Double) {
        grab(x, y)
        val place = onGround(x, y) ?: camera.target
        val radius = max(camera.distance / zoom, min(minDistance, camera.distance))
        val k = radius / camera.distance
        val target = place + (camera.target - place) * k
        val offset = (camera.position - camera.target) * k
        show({ View(target, target + offset) }, smooth = true)
        // Turning the phone must keep the place, not come back to this exact view
        currentView = null
    }

    /** Comes closer to the middle of the view (2 = twice closer). Presses in a row add up. */
    fun zoom(k: Double) = step { Around((it.radius / k).coerceIn(min(minDistance, it.radius), max(extent * 4, it.radius)), it.phi, it.theta) }

    /** Turns the view until north is up. */
    fun faceNorth() = step { Around(it.radius, it.phi, 0.0) }

    /**
     * Looks straight down with north up, or from the side again. With [reframe], the view asked for last is worked out
     * again; otherwise, or once the person has moved the map, the same place stays in the middle.
     */
    fun flatten(flat: Boolean, reframe: Boolean) {
        val view = currentView
        if (reframe && view != null) show(view, smooth = true)
        else step { if (flat) Around(it.radius, STEEPEST, 0.0) else Around(it.radius, SLANTED, it.theta) }
    }

    private fun step(change: (Around) -> Around) {
        val going = move
        // At rest, the target is first brought back to the ground in view
        if (going == null) grab(camera.width / 2 - camera.offsetX, camera.height / 2 - camera.offsetY)
        val target = going?.b ?: camera.target
        val to = change(going?.to ?: around(camera.position - camera.target))
        show({ View(target, target + to.offset()) }, smooth = true, STEP)
        // Turning the phone must keep the place, not come back to this exact view
        currentView = null
    }

    /** True while the camera is still moving. [dt] in seconds. */
    fun update(dt: Double): Boolean {
        move?.let { m ->
            m.t = min(1.0, m.t + dt / m.seconds)
            val k = m.t * m.t * m.t * (m.t * (m.t * 6 - 15) + 10)
            val at = Around(
                m.from.radius * (m.to.radius / m.from.radius).pow(k),
                m.from.phi + (m.to.phi - m.from.phi) * k, m.from.theta + (m.to.theta - m.from.theta) * k,
            )
            val target = m.a + (m.b - m.a) * k
            place(target, target + at.offset())
            if (m.t >= 1) move = null
            return move != null
        }
        fling?.let { f ->
            val x = f.x + f.vx * dt
            val y = f.y + f.vy * dt
            drag(f.x, f.y, x, y)
            val k = exp(-FRICTION * dt)
            f.vx *= k
            f.vy *= k
            // The place is only a handle: it must not slide to the horizon
            if (hypot(f.vx, f.vy) < SLOWEST) fling = null
            return fling != null
        }
        return false
    }

    /** The trail is loaded again: same view, for the size the screen has now. */
    fun settle() {
        currentView?.let { show(it, smooth = false) } ?: place(camera.target, camera.position)
    }

    /** Ground held by a finger: on a level plane, or it would jump over ridges. */
    private fun onGround(x: Double, y: Double): Vec3? {
        val ray = camera.ray(x, y)
        val t = (grabbed - camera.position.y) / ray.y
        return if (ray.y < -0.02 && t > 0 && t < camera.distance * 8) camera.position + ray * t else null
    }

    private fun place(target: Vec3, position: Vec3) {
        var t = target
        var p = position
        area?.let {
            // The camera comes along, or it would turn round at the border
            val inside = Vec3(t.x.coerceIn(it.minX, it.maxX), t.y, t.z.coerceIn(-it.maxY, -it.minY))
            p += inside - t
            t = inside
        }
        // Closer views may come closer to the ground, even on a large map
        val floor = heightAt.under(p) + max(3.0, min(extent * 0.012, (p - t).length * 0.1))
        if (p.y < floor) p = p.copy(y = floor)
        val distance = (p - t).length
        camera = camera.copy(position = p, target = t, near = max(0.5, distance * 0.01), far = distance + extent * 6)
    }

    private fun around(offset: Vec3) =
        offset.length.let { Around(it, acos((offset.y / it).coerceIn(-1.0, 1.0)), atan2(offset.x, offset.z)) }
}
