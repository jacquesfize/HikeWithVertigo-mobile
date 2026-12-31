package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.TrackSample
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

internal const val WALK_FOV = 65.0
/** A calm walk, four times faster than in reality. */
private const val WALK_SPEED = 1.4 * 4
/** Fastest automatic turn, radians per second. */
private const val MAX_TURN = 0.6

/** A finger crossing the short side of the screen turns the head by this much, degrees: turning round takes two or three moves. */
private const val LOOK = 75.0
/** Up and down there is less to see, and the horizon should stay steady. */
private const val LOOK_UP = 0.6
/** How fast the head stops turning after a flick, per second. */
private const val LOOK_FRICTION = 4.0
/** Radians per second. */
private const val FASTEST_LOOK = 6.0
private const val SLOWEST_LOOK = 0.02

/** Where the person stands on the trail, where they look, and how they move. Knows nothing of loading or drawing. */
internal class Walker(private val animated: () -> Boolean = { true }) {
    private var samples = emptyList<TrackSample>()
    /** Null until its terrain is loaded: then nothing moves, and there is no view. */
    var path: WalkPath? = null
        private set
    /** Metres along the trail. */
    var dist = 0.0
        private set
    var playing = false
    /** Where the automatic walk stops. */
    var goal = 0.0
    /** Walking by hand: 1 along the trail, -1 against it. */
    var moving = 0
    /** Metres per second, negative against the trail. */
    private var speed = 0.0
    var heading = 0.0
        private set
    /** Where the person looks, relative to the direction of the trail. */
    var yaw = 0.0
        private set
    private var pitch = 0.0
    private var slope = 0.0
    /** The head going on turning after a flick, radians per second. */
    private var spin = 0.0
    private var nod = 0.0
    /** Two blocks differ by a few centimetres: this gap closes slowly instead of jolting the view. */
    private var gap = Vec3(0.0, 0.0, 0.0)

    /** Walking direction, 0 when standing. */
    val direction get() = if (playing) 1 else moving

    /** Leaves the loaded terrain, for a place whose terrain is still to come. */
    fun leave(dist: Double) {
        path = null
        this.dist = dist
        rest()
        speed = 0.0
    }

    /** Arrives on a new path, looking straight ahead. */
    fun arrive(samples: List<TrackSample>, path: WalkPath?) {
        this.samples = samples
        this.path = path
        yaw = 0.0
        pitch = -0.08
        rest()
        standAt(dist)
    }

    /** Goes on along another path from the same place. */
    fun switchTo(next: WalkPath) {
        val before = position()
        path = next
        dist = dist.coerceIn(next.from, next.to)
        gap = Vec3(0.0, 0.0, 0.0)
        val after = position()
        if (before != null && after != null) gap = before - after
    }

    /** Jumps to a position on the loaded terrain, facing along the path. */
    fun standAt(next: Double) {
        val path = path ?: return
        dist = next.coerceIn(path.from, path.to)
        val pose = path.at(dist)
        heading = pose.heading
        slope = pose.pitch
        speed = 0.0
        gap = Vec3(0.0, 0.0, 0.0)
    }

    /** Turns the head, radians. */
    fun look(right: Double, up: Double) {
        yaw += right
        pitch = (pitch + up).coerceIn(-1.4, 1.2)
    }

    /** The head goes on turning at this speed, radians per second, and slows down. */
    fun fling(right: Double, up: Double) {
        if (!animated()) return
        spin = right.coerceIn(-FASTEST_LOOK, FASTEST_LOOK)
        nod = up.coerceIn(-FASTEST_LOOK, FASTEST_LOOK)
    }

    /** Stops the head where it is. */
    fun rest() {
        spin = 0.0
        nod = 0.0
    }

    private fun turnHead(dt: Double) {
        if (spin == 0.0 && nod == 0.0) return
        // Exact way made while slowing down: the same at any frame rate
        val k = exp(-LOOK_FRICTION * dt)
        look(spin * (1 - k) / LOOK_FRICTION, nod * (1 - k) / LOOK_FRICTION)
        spin *= k
        nod *= k
        if (hypot(spin, nod) < SLOWEST_LOOK) rest()
    }

    /** Direction in which the walker stands at the edge of the loaded terrain and wants to go on; 0 if none. */
    fun blocked(): Int {
        val path = path ?: return 0
        val d = direction
        return if (if (d > 0) dist >= path.to else d < 0 && dist <= path.from) d else 0
    }

    /** The trail itself goes no further, whatever is loaded. */
    fun atTrailEnd(direction: Int): Boolean {
        val path = path ?: return false
        return if (direction > 0) dist == path.to && !goesOn(samples, path.last, 1) else dist == path.from && !goesOn(samples, path.first, -1)
    }

    /** Metres left on the loaded path. */
    fun left(direction: Int) = path?.let { if (direction > 0) it.to - dist else dist - it.from } ?: 0.0

    /** One step of time, in seconds. True when the person has walked. */
    fun advance(dt: Double): Boolean {
        val path = path ?: return false
        turnHead(dt)
        // Ease in and out of the walk
        speed += (direction * WALK_SPEED - speed) * min(1.0, dt * 3)
        if (direction == 0 && abs(speed) < 0.05) speed = 0.0
        gap = if (gap.length > 0.003) gap * exp(-dt * 2) else Vec3(0.0, 0.0, 0.0)
        if (speed == 0.0) return false
        dist = (dist + speed * dt).coerceIn(path.from, path.to)
        if (playing && dist >= goal) {
            dist = goal
            speed = 0.0
            playing = false
        }
        val pose = path.at(dist)
        slope += (pose.pitch - slope) * min(1.0, dt * 2)
        // Each block counts its angles from its own start
        val turn = shortTurn(pose.heading - heading) * min(1.0, dt * 2)
        heading += turn.coerceIn(-MAX_TURN * dt, MAX_TURN * dt)
        val wall = blocked()
        if (wall != 0) {
            speed = 0.0
            if (atTrailEnd(wall)) {
                playing = false
                moving = 0
            }
        }
        return true
    }

    /** Something still moves. Waiting for terrain needs no drawing. */
    val active get() = path != null && (gap.length > 0 || spin != 0.0 || nod != 0.0 || speed != 0.0 || (direction != 0 && blocked() == 0))

    private fun position() = path?.at(dist)?.let { toWorld(it.x, it.y, it.eye) + gap }

    /** What the person sees, for a view of this size in dp. Null while there is no terrain. */
    fun camera(width: Double, height: Double, offsetY: Double, far: Double): Camera? {
        val eye = position() ?: return null
        val up = (pitch + slope).coerceIn(-1.5, 1.5)
        val turn = heading + yaw
        val gaze = Vec3(sin(turn) * cos(up), sin(up), -cos(turn) * cos(up))
        return Camera(eye, eye + gaze, width, height, offsetY, fov = WALK_FOV, near = 0.2, far = far)
    }

    /** The view follows a finger, or goes on after it: dp, or dp per second, for a view of this size. */
    fun turn(x: Double, y: Double, width: Double, height: Double, act: (right: Double, up: Double) -> Unit) {
        val perDp = LOOK * PI / 180 / min(width, height)
        act(-x * perDp, y * perDp * LOOK_UP)
    }
}
