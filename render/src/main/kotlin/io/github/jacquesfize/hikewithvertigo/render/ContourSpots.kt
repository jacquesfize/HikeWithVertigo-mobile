package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.HeightAt
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/** Metres between two contour lines, as on French hiking maps. Every fifth one is thicker. */
internal const val CONTOUR_STEP = 10

/** Distance between two altitudes on screen, and between two of the same line, dp. */
private const val APART = 105.0
private const val SAME_APART = 260.0
/** Room kept between an altitude and the trail. */
private const val TRAIL_AIR = 24.0
/** Lines closer than this on screen are too tight for an altitude to clearly belong to one. */
private const val TIGHT = 15.0
/** From this distance between thin lines on screen, they get an altitude too. */
private const val ROOMY = 34.0
/** Half the length of a label: its line must be nearly straight over it. */
private const val HALF = 17.0

/** An altitude to write on its line. [along] is another point of the line. */
internal class ContourSpot(val position: Vec3, val level: Int, val along: Vec3, val x: Double, val y: Double)

/**
 * Looks for places spread over the screen where a line is nearly straight and has room around it.
 * Zooming in spreads the lines, so more of them get their altitude: every 50 m from afar, every 10 m up close.
 */
internal fun findContourSpots(camera: Camera, reach: Double, ground: HeightAt, trail: List<ScreenPoint>): List<ContourSpot> {
    val found = mutableListOf<ContourSpot>()
    val gap = APART * 0.6
    var sy = gap / 2
    while (sy < camera.height) {
        var sx = gap / 2
        while (sx < camera.width) {
            spotAt(camera, sx, sy, reach, ground)?.let { spot ->
                val free = found.none { hypot(it.x - spot.x, it.y - spot.y) < if (it.level == spot.level) SAME_APART else APART } &&
                    trail.none { hypot(it.x - spot.x, it.y - spot.y) < TRAIL_AIR }
                if (free) found += spot
            }
            sx += gap
        }
        sy += gap
    }
    return found
}

private fun spotAt(camera: Camera, sx: Double, sy: Double, reach: Double, ground: HeightAt): ContourSpot? {
    val start = hitGround(camera.position, camera.ray(sx, sy), reach, ground) ?: return null
    // About ten pixels of ground: finer bumps do not matter
    val d = 10 * camera.unit((start - camera.position).length)
    fun east(x: Double, y: Double) = (ground.at(x + d, y) - ground.at(x - d, y)) / (2 * d)
    fun north(x: Double, y: Double) = (ground.at(x, y + d) - ground.at(x, y - d)) / (2 * d)
    fun screen(x: Double, y: Double) = camera.project(toWorld(x, y, ground.at(x, y)))
    /** Screen distance between two thin lines at a place. */
    fun spacing(x: Double, y: Double): Double {
        val gx = east(x, y)
        val gy = north(x, y)
        val slope = hypot(gx, gy)
        val a = screen(x, y)
        val b = screen(x + gx / slope * d, y + gy / slope * d)
        return hypot(b.x - a.x, b.y - a.y) * CONTOUR_STEP / (slope * d)
    }

    var x = start.x
    var y = -start.z
    val height = ground.at(x, y)
    if (height.isNaN()) return null
    val step = CONTOUR_STEP * if (spacing(x, y) >= ROOMY) 1 else 5
    val level = (height / step).roundToInt() * step
    repeat(8) {
        val gx = east(x, y)
        val gy = north(x, y)
        val slope = hypot(gx, gy)
        // Short moves: the slope changes on the way
        val move = ((level - ground.at(x, y)) / slope).coerceIn(-4 * d, 4 * d)
        x += gx / slope * move
        y += gy / slope * move
    }
    val room = spacing(x, y)
    // Written so that unknown ground, NaN, is refused as well
    if (!(abs(ground.at(x, y) - level) < 0.5) || !(room * (step / CONTOUR_STEP) >= TIGHT)) return null
    val position = toWorld(x, y, level.toDouble())
    val at = camera.project(position)
    if (!at.seen) return null
    val gx = east(x, y)
    val gy = north(x, y)
    val slope = hypot(gx, gy)
    val tx = -gy / slope
    val ty = gx / slope
    val along = toWorld(x + tx * d, y + ty * d, level.toDouble())
    val next = camera.project(along)
    val pace = max(1e-9, hypot(next.x - at.x, next.y - at.y) / d)
    for (side in intArrayOf(-1, 1)) {
        val far = side * HALF / pace
        if (!(abs(ground.at(x + tx * far, y + ty * far) - level) / CONTOUR_STEP * room < 5)) return null
    }
    return if (isClear(position, camera.position, ground)) ContourSpot(position, level, along, at.x, at.y) else null
}
