package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

private const val TIMEOUT_SECONDS = 15
/** Largest angle between the track and a path that can be the same trail, degrees. */
private const val MAX_ANGLE = 40.0
/** Bonus in metres for staying on the same OSM way, so parallel paths do not alternate. */
private const val STAY = 3.0
private val TRAILS = listOf("path", "footway", "steps", "bridleway", "via_ferrata", "ladder")
/** Matched so that a walk along a road is not mistaken for the path beside it. */
private val ROADS = listOf(
    "track", "cycleway", "pedestrian", "living_street", "service", "residential", "unclassified", "road", "tertiary", "secondary", "primary",
)
private val SAC = mapOf(
    "strolling" to 1, "hiking" to 1, "mountain_hiking" to 2, "demanding_mountain_hiking" to 3,
    "alpine_hiking" to 4, "demanding_alpine_hiking" to 5, "difficult_alpine_hiking" to 6,
)

private fun distanceToSegment(px: Double, py: Double, a: Point, b: Point): Double {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val l = dx * dx + dy * dy
    val t = if (l > 0) min(1.0, max(0.0, ((px - a.x) * dx + (py - a.y) * dy) / l)) else 0.0
    return hypot(px - a.x - t * dx, py - a.y - t * dy)
}

/** Side of the map squares asked for, in squares per degree: about 2 km. */
private const val SQUARES = 50
/** Margin around the trail when choosing squares, degrees: more than [Analysis.OSM_MATCH] everywhere the app works. */
private const val PAD = 0.0004

/** Border of a square, in degrees with two decimals. Whole hundredths, so no rounding is involved. */
private fun edge(index: Int): String {
    val hundredths = abs(index) * (100 / SQUARES)
    return "${if (index < 0) "-" else ""}${hundredths / 100}.${(hundredths % 100).toString().padStart(2, '0')}"
}

/**
 * Asks for whole map squares, never for the route: the trail itself stays on the phone
 * and is matched here. Neighbouring squares of a row are merged to keep the query short.
 */
fun buildQuery(samples: List<TrackSample>): String {
    val rows = mutableMapOf<Int, MutableSet<Int>>()
    for (s in samples) {
        val padLon = PAD / cos((s.lat * PI) / 180)
        for (lat in doubleArrayOf(s.lat - PAD, s.lat + PAD)) {
            val row = rows.getOrPut(floor(lat * SQUARES).toInt()) { mutableSetOf() }
            for (lon in doubleArrayOf(s.lon - padLon, s.lon + padLon)) row += floor(lon * SQUARES).toInt()
        }
    }
    val highways = "[highway~\"^(${(TRAILS + ROADS).joinToString("|")})$\"]"
    val parts = StringBuilder()
    for ((row, columns) in rows.entries.sortedBy { it.key }) {
        val list = columns.sorted()
        var i = 0
        while (i < list.size) {
            val first = list[i]
            while (i + 1 < list.size && list[i + 1] == list[i] + 1) i++
            val box = "(${edge(row)},${edge(first)},${edge(row + 1)},${edge(list[i] + 1)})"
            parts.append("way$box$highways;node$box[~\"^(safety_rope|ladder|rungs)$\"~\".\"];node$box[highway=ladder];")
            i++
        }
    }
    return "[out:json][timeout:$TIMEOUT_SECONDS];($parts);out tags geom;"
}

private typealias Tags = Map<String, String>

private fun yes(value: String?) = value != null && value != "no"

/** Boardwalks sit on the ground. */
private fun isBridge(tags: Tags) = yes(tags["bridge"]) && tags["bridge"] != "boardwalk"
private fun isRoadBridge(tags: Tags) = isBridge(tags) && tags["highway"] in ROADS

private fun equipmentOf(tags: Tags): List<Equipment> = buildList {
    val highway = tags["highway"]
    if (highway == "via_ferrata" || yes(tags["via_ferrata_scale"])) add(Equipment.VIA_FERRATA)
    if (highway == "ladder" || yes(tags["ladder"]) || yes(tags["rungs"])) add(Equipment.LADDER)
    if (yes(tags["safety_rope"])) add(Equipment.CABLE)
    if (yes(tags["assisted_trail"])) add(Equipment.ASSISTED)
    if (isBridge(tags) && highway in TRAILS) add(Equipment.BRIDGE)
}

private class Way(val line: List<Point>, val tags: Tags) {
    var used = false
    private val minX = line.minOf { it.x } - Analysis.OSM_MATCH
    private val maxX = line.maxOf { it.x } + Analysis.OSM_MATCH
    private val minY = line.minOf { it.y } - Analysis.OSM_MATCH
    private val maxY = line.maxOf { it.y } + Analysis.OSM_MATCH

    /** Distance to the closest part of the way going in the same direction, or Infinity. */
    fun compatible(p: TrackSample, heading: Point): Double {
        var best = Double.POSITIVE_INFINITY
        if (p.x < minX || p.x > maxX || p.y < minY || p.y > maxY) return best
        for (i in 1..<line.size) {
            val a = line[i - 1]
            val b = line[i]
            val d = distanceToSegment(p.x, p.y, a, b)
            if (d > Analysis.OSM_MATCH || d >= best) continue
            val l = hypot(b.x - a.x, b.y - a.y)
            if (l == 0.0) continue
            val cos = abs(((b.x - a.x) * heading.x + (b.y - a.y) * heading.y) / l)
            if (cos >= MIN_COS) best = d
        }
        return best
    }

    fun touches(p: Point) = line.any { hypot(p.x - it.x, p.y - it.y) < 1 }

    private companion object {
        val MIN_COS = cos((MAX_ANGLE * PI) / 180)
    }
}

/** Assigns OSM tags to the samples that really walk on each way. One entry per sample. */
fun matchOsm(samples: List<TrackSample>, elements: List<OsmElement>, origin: LonLat): List<OsmFacts> {
    val facts = MutableList(samples.size) { OsmFacts() }
    val ahead = headings(samples)
    val ways = elements
        .filter { it.type == "way" && it.tags.isNotEmpty() }
        .map { e -> e.geometry.filterNotNull().map { toLocal(it.lon, it.lat, origin) } to e.tags }
        .filter { (line) -> line.size > 1 }
        .map { (line, tags) -> Way(line, tags) }

    var previous: Way? = null
    samples.forEachIndexed { i, s ->
        if (i > 0 && samples[i - 1].segment != s.segment) previous = null
        var best: Way? = null
        var cost = Double.POSITIVE_INFINITY
        for (way in ways) {
            val c = way.compatible(s, ahead[i]) - (if (way === previous) STAY else 0.0)
            if (c < cost) {
                cost = c
                best = way
            }
        }
        previous = best
        if (best == null) return@forEachIndexed
        best.used = true
        val tags = best.tags
        facts[i] = OsmFacts(equipmentOf(tags), isRoadBridge(tags), SAC[tags["sac_scale"]], yes(tags["tunnel"]) && tags["tunnel"] != "culvert")
    }

    fun nearest(p: Point): Int {
        var index = -1
        var distance = Analysis.OSM_MATCH
        samples.forEachIndexed { i, s ->
            val d = hypot(s.x - p.x, s.y - p.y)
            if (d <= distance) {
                distance = d
                index = i
            }
        }
        return index
    }
    fun add(i: Int, list: List<Equipment>) {
        facts[i] = facts[i].copy(equipment = (facts[i].equipment + list).distinct())
    }

    // Ladders and bridges are often shorter than the gap between two samples
    for (way in ways) {
        val equipment = equipmentOf(way.tags)
        val roadBridge = isRoadBridge(way.tags)
        if (way.used || (equipment.isEmpty() && !roadBridge)) continue
        val first = way.line.first()
        val last = way.line.last()
        if (hypot(last.x - first.x, last.y - first.y) > 2 * Analysis.STEP) continue
        val i = nearest(Point((first.x + last.x) / 2, (first.y + last.y) / 2))
        if (i < 0 || !way.compatible(samples[i], ahead[i]).isFinite()) continue
        // Both ends must continue on ways the trail follows, or it belongs to another path
        val joined = listOf(first, last).all { end -> ways.any { it.used && it.touches(end) } }
        if (!joined) continue
        add(i, equipment)
        if (roadBridge) facts[i] = facts[i].copy(roadBridge = true)
    }
    for (e in elements) {
        if (e.type != "node" || e.tags.isEmpty() || e.lat == null || e.lon == null) continue
        val p = toLocal(e.lon, e.lat, origin)
        val i = nearest(p)
        if (i >= 0 && ways.any { it.used && it.touches(p) }) add(i, equipmentOf(e.tags))
    }
    return facts
}
