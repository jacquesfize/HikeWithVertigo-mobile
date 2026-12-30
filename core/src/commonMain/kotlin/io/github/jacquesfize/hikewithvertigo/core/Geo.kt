package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

private const val R = 6378137.0
private const val RAD = PI / 180

fun mercatorX(lon: Double) = R * lon * RAD
fun mercatorY(lat: Double) = R * ln(tan(PI / 4 + (lat * RAD) / 2))
/** Local metres per Mercator metre. */
fun localScale(origin: LonLat) = cos(origin.lat * RAD)

fun toLocal(lon: Double, lat: Double, origin: LonLat): Point {
    val k = localScale(origin)
    return Point((mercatorX(lon) - mercatorX(origin.lon)) * k, (mercatorY(lat) - mercatorY(origin.lat)) * k)
}

fun toLonLat(x: Double, y: Double, origin: LonLat): LonLat {
    val k = localScale(origin)
    val my = mercatorY(origin.lat) + y / k
    return LonLat(lon = origin.lon + x / k / R / RAD, lat = (2 * atan(exp(my / R)) - PI / 2) / RAD)
}

fun toMercatorBounds(b: Bounds, origin: LonLat): Bounds {
    val k = localScale(origin)
    val ox = mercatorX(origin.lon)
    val oy = mercatorY(origin.lat)
    return Bounds(ox + b.minX / k, oy + b.minY / k, ox + b.maxX / k, oy + b.maxY / k)
}

val Bounds.longestSide get() = max(maxX - minX, maxY - minY)

fun Bounds.pad(by: Double) = Bounds(minX - by, minY - by, maxX + by, maxY + by)

/** Square of this side around a point, moved to stay inside the bounds; shorter sides are kept whole. */
fun Bounds.crop(centre: Point, side: Double): Bounds {
    fun range(low: Double, high: Double, middle: Double): Pair<Double, Double> {
        if (high - low <= side) return low to high
        val start = min(max(middle - side / 2, low), high - side)
        return start to start + side
    }
    val (x0, x1) = range(minX, maxX, centre.x)
    val (y0, y1) = range(minY, maxY, centre.y)
    return Bounds(x0, y0, x1, y1)
}
