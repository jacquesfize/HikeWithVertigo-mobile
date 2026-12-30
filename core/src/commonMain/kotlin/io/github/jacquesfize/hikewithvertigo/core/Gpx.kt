package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** GPX rules that do not depend on how the XML is read. */

private const val MIN_LENGTH = 100.0
private const val RAD = PI / 180

/** Great-circle distance in metres. */
fun haversine(lon1: Double, lat1: Double, lon2: Double, lat2: Double): Double {
    val dLat = sin(((lat2 - lat1) * RAD) / 2)
    val dLon = sin(((lon2 - lon1) * RAD) / 2)
    val s = dLat * dLat + cos(lat1 * RAD) * cos(lat2 * RAD) * dLon * dLon
    return 2 * 6371008.8 * asin(min(1.0, sqrt(s)))
}

fun haversine(a: GpxPoint, b: GpxPoint) = haversine(a.lon, a.lat, b.lon, b.lat)

/**
 * Drops points without a usable position and repeated ones. Coordinates that could not be read must be
 * given as NaN: zero would put them in the Gulf of Guinea.
 */
fun cleanPoints(points: List<GpxPoint>): List<GpxPoint> {
    val kept = mutableListOf<GpxPoint>()
    for (p in points) {
        // Web Mercator stops near 85 degrees
        if (!(abs(p.lat) <= 85 && abs(p.lon) <= 180)) continue
        val last = kept.lastOrNull()
        if (last != null && last.lat == p.lat && last.lon == p.lon) continue
        kept += if (p.ele != null && !p.ele.isFinite()) p.copy(ele = null) else p
    }
    return kept
}

/**
 * Diagonal of the area covered, gaps included, km. The length alone does not limit the
 * terrain to load: far-apart segments, or a line across the date line, add almost nothing to it.
 */
fun extentKm(segments: List<List<GpxPoint>>): Double {
    var minLat = 90.0
    var maxLat = -90.0
    var minLon = 180.0
    var maxLon = -180.0
    for (s in segments) for (p in s) {
        minLat = min(minLat, p.lat)
        maxLat = max(maxLat, p.lat)
        minLon = min(minLon, p.lon)
        maxLon = max(maxLon, p.lon)
    }
    val widest = if (minLat <= 0 && maxLat >= 0) 0.0 else min(abs(minLat), abs(maxLat))
    return 111.32 * hypot(maxLat - minLat, (maxLon - minLon) * cos(widest * RAD))
}

/** Keeps the segments that hold a line, and refuses files the app cannot handle with a [GpxException]. */
fun checkGpx(name: String?, segments: List<List<GpxPoint>>): ParsedGpx {
    val usable = segments.filter { it.size > 1 }
    if (usable.isEmpty()) throw GpxException(GpxErrorCode.EMPTY)
    var length = 0.0
    for (s in usable) for (i in 1..<s.size) length += haversine(s[i - 1], s[i])
    if (length < MIN_LENGTH) throw GpxException(GpxErrorCode.TOO_SHORT)
    if (length > Analysis.MAX_LENGTH_KM * 1000 || extentKm(usable) > Analysis.MAX_EXTENT_KM) throw GpxException(GpxErrorCode.TOO_LONG)
    return ParsedGpx(name, usable)
}
