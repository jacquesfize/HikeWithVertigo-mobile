package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.Section
import kotlin.math.hypot

/** A finger is less precise than a mouse, dp. */
internal const val TOUCH_TOLERANCE = 24.0

/** Section whose drawn line passes closest to a place on screen, within [tolerance]. */
internal fun nearestSection(
    sections: List<Section>, points: List<Vec3>, camera: Camera, px: Double, py: Double, tolerance: Double = TOUCH_TOLERANCE,
): Section? {
    var best: Section? = null
    var bestDistance = tolerance
    for (section in sections) {
        var before: ScreenPoint? = null
        for (i in section.start..section.end) {
            val here = camera.project(points[i])
            if (here.depth !in camera.near..camera.far) {
                before = null
                continue
            }
            val distance = toSegment(px, py, before ?: here, here)
            if (distance < bestDistance) {
                bestDistance = distance
                best = section
            }
            before = here
        }
    }
    return best
}

private fun toSegment(px: Double, py: Double, a: ScreenPoint, b: ScreenPoint): Double {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val length = dx * dx + dy * dy
    val t = if (length > 0) (((px - a.x) * dx + (py - a.y) * dy) / length).coerceIn(0.0, 1.0) else 0.0
    return hypot(px - a.x - t * dx, py - a.y - t * dy)
}
