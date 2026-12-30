package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.HeightAt
import io.github.jacquesfize.hikewithvertigo.core.HeightGrid
import io.github.jacquesfize.hikewithvertigo.core.Point
import io.github.jacquesfize.hikewithvertigo.core.crop
import io.github.jacquesfize.hikewithvertigo.core.longestSide
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Smallest half side, metres: finer than this the LiDAR holds nothing more. */
private const val MIN_HALF = 120.0
/** Share of the side over which the square melts into the terrain around it. */
private const val EDGE = 0.08

internal class Look(val x: Double, val y: Double, val distance: Double)

/** Ground seen at the centre of the free part of the screen. */
internal fun lookPoint(camera: Camera, heightAt: HeightAt): Look {
    val reach = camera.distance
    val hit = hitGround(camera.position, camera.back * -1.0, reach * 2, heightAt, 240)
    return if (hit != null) Look(hit.x, -hit.z, (hit - camera.position).length) else Look(camera.target.x, -camera.target.z, reach)
}

/** Square to load for a view, kept inside the overview. */
internal fun detailBounds(look: Look, aspect: Double, area: Bounds): Bounds =
    area.crop(Point(look.x, look.y), 2 * max(MIN_HALF, 0.6 * look.distance * max(1.0, aspect)))

/** True when a loaded square still serves the wanted one, so small moves load nothing. */
internal fun stillFits(have: Bounds, want: Bounds): Boolean {
    val scale = want.longestSide / have.longestSide
    if (scale < 0.6 || scale > 1.5) return false
    val dx = abs(want.minX + want.maxX - have.minX - have.maxX) / 2
    val dy = abs(want.minY + want.maxY - have.minY - have.maxY) / 2
    return dx <= (have.maxX - have.minX) * 0.2 && dy <= (have.maxY - have.minY) * 0.2
}

/** Brings the heights along the border to those of the coarse terrain, leaving no step or gap. */
internal fun blendEdges(grid: HeightGrid, around: HeightAt): HeightGrid {
    val b = grid.bounds
    val w = grid.width
    val h = grid.height
    val margin = max(2.0, min(w, h) * EDGE)
    val data = FloatArray(grid.data.size) { i ->
        val v = grid.data[i]
        val c = i % w
        val r = i / w
        val t = min(1.0, minOf(minOf(c, r), minOf(w - 1 - c, h - 1 - r)) / margin)
        if (t == 1.0) return@FloatArray v
        val outer = around.at(b.minX + (c + 0.5) / w * (b.maxX - b.minX), b.maxY - (r + 0.5) / h * (b.maxY - b.minY))
        if (outer.isNaN()) v else if (v.isNaN()) outer.toFloat() else (outer + (v - outer) * t * t * (3 - 2 * t)).toFloat()
    }
    return HeightGrid(b, w, h, data, grid.source, grid.patched)
}
