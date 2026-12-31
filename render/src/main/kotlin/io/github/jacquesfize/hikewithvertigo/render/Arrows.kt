package io.github.jacquesfize.hikewithvertigo.render

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Sizes in dp: the arrows look equally large on every screen. */
private const val HALF_WIDTH = 46.0
private const val DEPTH = 30.0
private const val THICKNESS = 32.0
private const val OUTLINE = 5.0
/** From the middle of the pair to each arrow. */
private const val SPREAD = 60.0
/** Share of the height at which the pair lies, and the room the controls need under it. */
private const val PLACE = 0.76
private const val ROOM_BELOW = 190.0
/** In front of the eyes, metres. */
private const val AHEAD = 4.0
/** Seen flatter than this, radians, the arrows could no longer be read or touched. */
private const val FLATTEST = 0.55

private const val FILL = 0xFF6AB04C
private const val FILL_ACTIVE = 0xFF3F7327
private const val WHITE = 0xFFFFFFFF

/** Flat shape drawn over everything, as a fan. Points are x, y pairs from -1 to 1, y upwards. */
internal class Overlay(val points: FloatArray, val color: Long)

/** Chevron pointing up, grown by [extra] on every side. A fan from its first point fills it. */
private fun chevron(extra: Double): List<Pair<Double, Double>> {
    val w = HALF_WIDTH + extra
    val tip = DEPTH / 2 + THICKNESS / 2 + extra * 1.2
    val wing = -DEPTH / 2 + THICKNESS / 2 + extra * 0.4
    val thick = THICKNESS + extra * 1.8
    return listOf(0.0 to tip, w to wing, w to wing - thick, 0.0 to tip - thick, -w to wing - thick, -w to wing)
}
private val INNER = chevron(0.0)
private val OUTER = chevron(OUTLINE)

/**
 * Two arrows on the ground in front of the walker, one for each way along the trail. They turn with it but
 * stay at the same place of the view, wherever the person looks, and nothing hides them.
 * [heading] is the direction of the trail, [gaze] the one the person looks at. [covered]: bottom part hidden by panels, dp.
 */
internal class Arrows(private val camera: Camera, heading: Double, gaze: Double, covered: Double, private val open: List<Int>) {
    private val free = camera.height - covered
    private val ray = camera.ray(camera.width / 2, min(free * PLACE, free - ROOM_BELOW))
    private val middle = camera.position + ray * AHEAD
    private val unit = camera.unit(AHEAD)

    // On the ground, along the trail and across it; then tilted towards the eyes, around the horizontal line across the view
    private val tilt = max(0.0, FLATTEST + asin(ray.y))
    private val axis = Vec3(cos(gaze), 0.0, sin(gaze))
    private fun tilted(v: Vec3) = v * cos(tilt) + (axis cross v) * sin(tilt) + axis * ((axis dot v) * (1 - cos(tilt)))
    private val along = tilted(Vec3(sin(heading), 0.0, -cos(heading))) * unit
    private val across = tilted(Vec3(cos(heading), 0.0, sin(heading))) * unit

    private fun screen(way: Int, x: Double, y: Double) = camera.project(middle + along * (way * (SPREAD + y)) + across * (way * x))

    /** [active]: the arrow being followed, darker. */
    fun shapes(active: Int): List<Overlay> = open.flatMap { way ->
        listOf(OUTER to WHITE, INNER to if (way == active) FILL_ACTIVE else FILL).map { (shape, color) ->
            val points = FloatArray(shape.size * 2)
            shape.forEachIndexed { i, (x, y) ->
                val p = screen(way, x, y)
                points[i * 2] = (p.x / camera.width * 2 - 1).toFloat()
                points[i * 2 + 1] = (1 - p.y / camera.height * 2).toFloat()
            }
            Overlay(points, color)
        }
    }

    /** Where the middle of an arrow stands in the view, dp. */
    fun place(way: Int) = screen(way, 0.0, 0.0)

    /** Arrow at a point of the view, dp: 1 along the trail, -1 against it, 0 for neither. */
    fun at(x: Double, y: Double): Int {
        fun away(way: Int) = place(way).let { max(abs(x - it.x) / (HALF_WIDTH + 10), abs(y - it.y) / 32) }
        return open.minByOrNull(::away)?.takeIf { away(it) < 1 } ?: 0
    }
}
