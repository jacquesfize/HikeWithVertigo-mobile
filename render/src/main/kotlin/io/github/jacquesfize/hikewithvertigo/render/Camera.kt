package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.HeightAt
import io.github.jacquesfize.hikewithvertigo.core.Section
import io.github.jacquesfize.hikewithvertigo.core.Side
import io.github.jacquesfize.hikewithvertigo.core.TrackSample
import io.github.jacquesfize.hikewithvertigo.core.TrekAnalysis
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/*
 * Pure camera maths, without Android. The 3D world has x = east, y = height, z = south (as in the web app), in
 * metres and in doubles: only offsets from the camera reach the graphics card, so far places do not tremble.
 */

internal data class Vec3(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Double) = Vec3(x * k, y * k, z * k)
    infix fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    val length get() = sqrt(this dot this)
    fun normalized() = length.let { if (it > 0) this * (1 / it) else Vec3(0.0, 0.0, 1.0) }
}

/** Local metres (x east, y north) to the 3D world. */
internal fun toWorld(x: Double, y: Double, height: Double) = Vec3(x, height, -y)
internal fun HeightAt.under(p: Vec3) = at(p.x, -p.z)

/** A place on screen, in the units of the camera size, y downwards. */
internal class ScreenPoint(val x: Double, val y: Double, /** Metres in front of the camera. */ val depth: Double, val seen: Boolean)

/** An immutable view, so that it can be handed to other threads and compared. Sizes are in dp, like CSS pixels. */
internal data class Camera(
    val position: Vec3,
    val target: Vec3,
    val width: Double,
    val height: Double,
    /** Moves the picture up by this much: centres it in what the panels leave free. */
    val offsetY: Double = 0.0,
    /** Vertical, degrees. */
    val fov: Double = 40.0,
    val near: Double = 1.0,
    val far: Double = 10_000.0,
) {
    val back = (position - target).normalized()
    // Straight down, any direction is right: north stays up
    val right = (Vec3(0.0, 1.0, 0.0) cross back).let { if (it.length > 1e-9) it.normalized() else Vec3(1.0, 0.0, 0.0) }
    val up = back cross right
    val aspect = width / height
    /** Half the height of the picture, one metre away. */
    val tan = tan(fov * PI / 360)
    val distance get() = (position - target).length

    fun project(p: Vec3): ScreenPoint {
        val d = p - position
        val depth = -(d dot back)
        val x = width / 2 * (1 + (d dot right) / (depth * tan * aspect))
        val y = height / 2 * (1 - (d dot up) / (depth * tan)) - offsetY
        return ScreenPoint(x, y, depth, depth in near..far && x in 0.0..width && y in 0.0..height)
    }

    /** Direction of the ground seen at a place of the screen. */
    fun ray(x: Double, y: Double): Vec3 =
        (right * ((x / width * 2 - 1) * tan * aspect) + up * ((1 - (y + offsetY) / height * 2) * tan) - back).normalized()

    /** Metres of a thing this far away that cover one unit of the screen. */
    fun unit(depth: Double) = 2 * depth * tan / height

    /** Column-major matrix from metres around [origin] to the camera. */
    fun viewMatrix(origin: Vec3): FloatArray {
        val o = origin - position
        return doubleArrayOf(
            right.x, up.x, back.x, 0.0, right.y, up.y, back.y, 0.0, right.z, up.z, back.z, 0.0,
            right dot o, up dot o, back dot o, 1.0,
        ).toFloats()
    }

    fun projectionMatrix(): FloatArray = doubleArrayOf(
        1 / (tan * aspect), 0.0, 0.0, 0.0, 0.0, 1 / tan, 0.0, 0.0,
        0.0, -2 * offsetY / height, -(far + near) / (far - near), -1.0,
        0.0, 0.0, -2 * far * near / (far - near), 0.0,
    ).toFloats()

    private fun DoubleArray.toFloats() = FloatArray(size) { this[it].toFloat() }
}

/** First ground met by a ray, refined between the last two steps. */
internal fun hitGround(from: Vec3, ray: Vec3, reach: Double, heightAt: HeightAt, steps: Int = 200): Vec3? {
    fun below(d: Double) = (from + ray * d).let { it.y - heightAt.under(it) <= 0 }
    for (k in 1..steps) {
        if (!below(reach * k / steps)) continue
        var near = reach * (k - 1) / steps
        var far = reach * k / steps
        repeat(8) {
            val middle = (near + far) / 2
            if (below(middle)) far = middle else near = middle
        }
        return from + ray * far
    }
    return null
}

/** Walking direction around a sample, as a unit vector (x east, y north). */
internal fun headingAt(samples: List<TrackSample>, index: Int, radius: Int = 3): Direction {
    val segment = samples[index].segment
    var a = index
    var b = index
    while (a > 0 && index - a < radius && samples[a - 1].segment == segment) a--
    while (b < samples.size - 1 && b - index < radius && samples[b + 1].segment == segment) b++
    val dx = samples[b].x - samples[a].x
    val dy = samples[b].y - samples[a].y
    val length = hypot(dx, dy)
    return if (length > 0.01) Direction(dx / length, dy / length) else Direction(0.0, 1.0)
}

/** Horizontal unit vector, x east and y north. */
internal data class Direction(val x: Double, val y: Double) {
    /** Turned anticlockwise, radians. */
    fun turned(a: Double) = Direction(x * cos(a) - y * sin(a), x * sin(a) + y * cos(a))
}

/**
 * Unit vector from the path towards the drop, at the worst point of the section. A path may meet
 * a cliff at an angle, so the lowest ground is searched all over the exposed side.
 */
internal fun dropDirection(trek: TrekAnalysis, section: Section, heightAt: HeightAt): Direction {
    val heading = headingAt(trek.samples, section.peak)
    val m = trek.metrics.getOrNull(section.peak)
    val left = if (section.side == Side.BOTH) m != null && m.dropLeft > m.dropRight else section.side == Side.LEFT
    val normal = if (left) Direction(-heading.y, heading.x) else Direction(heading.y, -heading.x)
    val peak = trek.samples[section.peak]
    var best = normal
    var lowest = Double.POSITIVE_INFINITY
    for (degrees in -75..75 step 15) {
        val d = normal.turned(degrees * PI / 180)
        val height = doubleArrayOf(15.0, 30.0, 45.0).sumOf { heightAt.at(peak.x + d.x * it, peak.y + d.y * it) } / 3
        // Between similar directions, prefer facing the path squarely. NaN never wins.
        val cost = height + abs(degrees) * 0.08
        if (cost < lowest) {
            lowest = cost
            best = d
        }
    }
    return best
}

internal class View(val target: Vec3, val position: Vec3)

/**
 * Smallest distance showing all [points] from a given side, with a clear line of sight.
 * [elevation] is the height angle in degrees, raised when the terrain hides the target.
 * [margin] is the free space around the points, 1 = none. [free] is the share of the height not covered by panels.
 */
internal fun frameView(
    camera: Camera, points: List<Vec3>, target: Vec3, from: Direction, elevation: Int, minDistance: Double,
    heightAt: HeightAt, margin: Double = 1.15, free: Double = 1.0,
): View {
    val tanV = camera.tan / margin * free
    val tanH = camera.tan / margin * camera.aspect
    lateinit var view: View
    for (degrees in elevation..70 step 6) {
        val e = degrees * PI / 180
        val back = Vec3(from.x * cos(e), sin(e), -from.y * cos(e)).normalized()
        val right = (Vec3(0.0, 1.0, 0.0) cross back).normalized()
        val up = back cross right
        var distance = minDistance
        for (point in points) {
            val p = point - target
            val depth = p dot back
            distance = max(distance, max(depth + abs(p dot right) / tanH, depth + abs(p dot up) / tanV))
        }
        view = View(target, target + back * distance)
        if (isClear(target, view.position, heightAt)) break
    }
    return view
}

/** True when no ground stands between the camera and the target. */
internal fun isClear(target: Vec3, position: Vec3, heightAt: HeightAt): Boolean {
    val d = position - target
    for (k in 2..60) {
        val t = k / 60.0
        if (heightAt.at(target.x + d.x * t, -(target.z + d.z * t)) > target.y + 2 + d.y * t) return false
    }
    return true
}
