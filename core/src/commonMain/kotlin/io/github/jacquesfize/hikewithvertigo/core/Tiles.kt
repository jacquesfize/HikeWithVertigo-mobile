package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min

private const val WORLD = 2 * PI * 6378137
private const val TILE = 256

/** Inclusive ranges of tiles. [size]: side of one tile in Web Mercator metres. */
data class TilePlan(val z: Int, val size: Double, val x0: Int, val x1: Int, val y0: Int, val y1: Int) {
    val count get() = (x1 - x0 + 1).toLong() * (y1 - y0 + 1)
}

/** Tile range and zoom for an area in Web Mercator metres, about one tile pixel per image pixel. */
fun planTiles(mercator: Bounds, pixels: Int, maxZoom: Int, maxTiles: Int): TilePlan {
    var z = min(maxZoom, max(0, ceil(log2((WORLD / TILE) * (pixels / mercator.longestSide)) - 0.4).toInt()))
    while (true) {
        val last = (1 shl z) - 1
        val size = WORLD / (1 shl z)
        fun index(v: Double) = min(last, max(0, floor(v / size).toInt()))
        val plan = TilePlan(
            z, size, x0 = index(mercator.minX + WORLD / 2), x1 = index(mercator.maxX + WORLD / 2),
            y0 = index(WORLD / 2 - mercator.maxY), y1 = index(WORLD / 2 - mercator.minY),
        )
        // The zoom drops until the tiles fit the budget
        if (z == 0 || plan.count <= maxTiles) return plan
        z--
    }
}
