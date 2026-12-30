package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/** Metres between two contour lines, as on French hiking maps. Every fifth one is thicker. */
const val CONTOUR_STEP = 10

/** Distance between two altitudes on screen, and between two of the same line, dp. */
private const val APART = 105.0
private const val SAME_APART = 260.0
/** Room kept between an altitude and the trail, dp. */
private const val TRAIL_AIR = 24.0
/** Lines closer than this on screen are too tight for an altitude to clearly belong to one, dp. */
private const val TIGHT = 15.0
/** From this distance between thin lines on screen, they get an altitude too, dp. */
private const val ROOMY = 34.0
/** Half the length of a label: its line must be nearly straight over it, dp. */
private const val HALF = 17.0

/** Local frame: x east, y north, z height, metres. */
data class Point3(val x: Double, val y: Double, val z: Double)

/** Pixels from the top left corner. [seen]: inside the picture and in front of the camera. */
data class ScreenPoint(val x: Double, val y: Double, val seen: Boolean)

/** What placing altitudes needs from the 3D view. It must not move meanwhile: give a copy of the camera. */
interface ContourCamera {
    /** Size of the picture, pixels. */
    val width: Double
    val height: Double
    /** Vertical field of view, degrees. */
    val fov: Double
    val position: Point3
    fun project(x: Double, y: Double, z: Double): ScreenPoint
    /** Direction seen at a pixel, any length. */
    fun ray(px: Double, py: Double): Point3
}

/** Where to write [level], an altitude in metres. [along]: another place on the line, to turn the text along it. */
data class ContourSpot(val at: Point, val along: Point, val level: Int)

/** True when no ground stands between the camera and the target. */
fun isClear(target: Point3, camera: Point3, ground: HeightAt): Boolean {
    for (k in 2..60) {
        val t = k / 60.0
        val z = target.z + 2 + (camera.z - target.z) * t
        if (ground.at(target.x + (camera.x - target.x) * t, target.y + (camera.y - target.y) * t) > z) return false
    }
    return true
}

/** First ground met by a ray, refined between the last two steps. */
private fun hit(from: Point3, direction: Point3, reach: Double, ground: HeightAt): Point3? {
    val length = sqrt(direction.x * direction.x + direction.y * direction.y + direction.z * direction.z)
    fun at(d: Double) = (d / length).let { Point3(from.x + direction.x * it, from.y + direction.y * it, from.z + direction.z * it) }
    // False on unknown ground too
    fun below(d: Double) = at(d).let { it.z - ground.at(it.x, it.y) <= 0 }
    val steps = 200
    for (k in 1..steps) {
        if (!below((reach * k) / steps)) continue
        var near = (reach * (k - 1)) / steps
        var far = (reach * k) / steps
        repeat(8) {
            val middle = (near + far) / 2
            if (below(middle)) far = middle else near = middle
        }
        return at(far)
    }
    return null
}

/**
 * Looks for places spread over the screen where a line is nearly straight and has room around it.
 * Zooming in spreads the lines, so more of them get their altitude: every 50 m from afar, every 10 m up close.
 *
 * [reach]: how far to look, metres. [trail]: points along the trail, on screen. [density]: pixels in one dp.
 * Takes a while: run it in the background, once the camera rests.
 */
fun findContourSpots(camera: ContourCamera, reach: Double, ground: HeightAt, trail: List<Point>, density: Double = 1.0): List<ContourSpot> {
    class Found(val spot: ContourSpot, val x: Double, val y: Double)
    val found = mutableListOf<Found>()

    /** Label for the line nearest to a pixel, if it can be read there. */
    fun look(sx: Double, sy: Double): Found? {
        val eye = camera.position
        val start = hit(eye, camera.ray(sx, sy), reach, ground) ?: return null
        val distance = sqrt((eye.x - start.x) * (eye.x - start.x) + (eye.y - start.y) * (eye.y - start.y) + (eye.z - start.z) * (eye.z - start.z))
        // About ten dp of ground: finer bumps do not matter
        val d = (10 * density * 2 * distance * tan((camera.fov * PI) / 360)) / camera.height
        var x = start.x
        var y = start.y
        var gx = 0.0
        var gy = 0.0
        var slope = 0.0
        fun measure() {
            gx = (ground.at(x + d, y) - ground.at(x - d, y)) / (2 * d)
            gy = (ground.at(x, y + d) - ground.at(x, y - d)) / (2 * d)
            slope = hypot(gx, gy)
        }
        /** Screen distance between two thin lines here. Call [measure] first. */
        fun spacing(): Double {
            val x2 = x + (gx / slope) * d
            val y2 = y + (gy / slope) * d
            val a = camera.project(x, y, ground.at(x, y))
            val b = camera.project(x2, y2, ground.at(x2, y2))
            return (hypot(b.x - a.x, b.y - a.y) * CONTOUR_STEP) / (slope * d)
        }
        measure()
        val step = CONTOUR_STEP * (if (spacing() >= ROOMY * density) 1 else 5)
        val level = floor(ground.at(x, y) / step + 0.5) * step
        repeat(8) {
            measure()
            // Short moves: the slope changes on the way
            val move = max(-4 * d, min(4 * d, (level - ground.at(x, y)) / slope))
            x += (gx / slope) * move
            y += (gy / slope) * move
        }
        measure()
        val room = spacing()
        // Written so that unknown ground, NaN, is refused as well
        if (!(abs(ground.at(x, y) - level) < 0.5) || !(room * (step / CONTOUR_STEP) >= TIGHT * density)) return null
        val at = camera.project(x, y, level)
        if (!at.seen) return null
        val tx = -gy / slope
        val ty = gx / slope
        val next = camera.project(x + tx * d, y + ty * d, level)
        val pace = hypot(next.x - at.x, next.y - at.y) / d
        val straight = intArrayOf(-1, 1).all { side ->
            val far = (side * HALF * density) / pace
            (abs(ground.at(x + tx * far, y + ty * far) - level) / CONTOUR_STEP) * room < 5 * density
        }
        if (!straight || !isClear(Point3(x, y, level), eye, ground)) return null
        return Found(ContourSpot(Point(x, y), Point(x + tx * d, y + ty * d), level.toInt()), at.x, at.y)
    }

    val gap = APART * density * 0.6
    var sy = gap / 2
    while (sy < camera.height) {
        var sx = gap / 2
        while (sx < camera.width) {
            val new = look(sx, sy)
            sx += gap
            if (new == null) continue
            val crowded = found.any { hypot(it.x - new.x, it.y - new.y) < (if (it.spot.level == new.spot.level) SAME_APART else APART) * density }
            if (crowded || trail.any { hypot(it.x - new.x, it.y - new.y) < TRAIL_AIR * density }) continue
            found += new
        }
        sy += gap
    }
    return found.map { it.spot }
}
