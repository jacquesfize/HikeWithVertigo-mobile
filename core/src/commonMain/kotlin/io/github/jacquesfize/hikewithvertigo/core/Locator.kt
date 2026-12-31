package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Where someone stands on the trail. */
data class TrailPlace(
    /** Metres since the start of the trail. */
    val dist: Double,
    /** 1 along the trail, -1 backwards, 0 while unknown. */
    val direction: Int,
    /** Metres beside the line. */
    val offset: Double,
)

/** Steadies positions, and drops those that no one on foot could have reached. */
internal class Smoother {
    private var at: Point? = null
    private var time = 0L
    private var variance = 0.0
    private var strays = 0

    /** Null for a position that cannot be true. */
    fun add(p: Point, accuracy: Double, now: Long): Point? {
        val radius = max(accuracy, 1.0)
        val before = at
        val seconds = (now - time) / 1000.0
        if (before != null) {
            val possible = seconds * Following.TOP_SPEED + 2 * (radius + sqrt(variance))
            if (hypot(p.x - before.x, p.y - before.y) > possible && ++strays < Following.STRAYS) return null
        }
        val next = if (before == null || strays >= Following.STRAYS) {
            variance = radius * radius
            p
        } else {
            // One-dimensional Kalman filter: the better the position and the older the last one, the more it counts
            val spread = variance + (seconds * Following.PACE).let { it * it }
            val k = spread / (spread + radius * radius)
            variance = (1 - k) * spread
            Point(before.x + (p.x - before.x) * k, before.y + (p.y - before.y) * k)
        }
        strays = 0
        time = now
        at = next
        return next
    }
}

/**
 * Finds the place on the trail, also where it crosses itself or uses the same path twice. The nearest point is not
 * enough there: every pass nearby is followed at once, and the one that best explains the whole walk is kept.
 */
internal class Locator(private val samples: List<TrackSample>) {
    private class Pass(val dist: Double, val offset: Double)
    private class Track(val dist: Double, val offset: Double, val direction: Int, val trend: Double, val cost: Double, val from: Track?)

    private val total = max(samples.lastOrNull()?.dist ?: 0.0, 1.0)
    private var tracks = emptyList<Track>()
    private var current: Track? = null
    private var last: Point? = null
    private var time = 0L

    /** Metres between the last position and the nearest point of the trail. */
    var away = Double.POSITIVE_INFINITY
        private set

    /** Null when the trail is too far for a place on it to mean anything; what was known is kept for the return. */
    fun locate(p: Point, accuracy: Double, now: Long): TrailPlace? {
        val passes = passes(p, Following.OFF_TRAIL + accuracy)
        if (passes.isEmpty()) return null
        val walked = last?.let { hypot(p.x - it.x, p.y - it.y) } ?: 0.0
        val seconds = (now - time) / 1000.0
        val sigma = max(accuracy, Analysis.GPS_ERROR)
        val next = passes.map { pass ->
            val beside = min((pass.offset / sigma).let { it * it / 2 }, Passes.MAX_BESIDE)
            if (tracks.isEmpty()) Track(pass.dist, pass.offset, 0, 0.0, beside + pass.dist / total * Passes.LATE_START, null)
            else tracks.map { step(it, pass, beside, walked, seconds) }.minBy { it.cost }.takeIf { it.cost <= Passes.JUMP + beside }
                ?: Track(pass.dist, pass.offset, 0, 0.0, Passes.JUMP + beside, null)
        }
        val least = next.minOf { it.cost }
        val best = next.first { it.cost == least }
        val same = current?.let { c -> next.filter { it.from === c }.minByOrNull { it.cost } }
        val chosen = if (same != null && same.cost <= least + Passes.SWITCH) same else best
        // Rebuilt without the older ones, which would otherwise all stay in memory
        tracks = next.filter { it.cost - least <= Passes.GIVE_UP }.map { t ->
            Track(t.dist, t.offset, t.direction, t.trend, t.cost - least, null).also { if (t === chosen) current = it }
        }
        last = p
        time = now
        return TrailPlace(chosen.dist, chosen.direction, chosen.offset)
    }

    private fun step(t: Track, pass: Pass, beside: Double, walked: Double, seconds: Double): Track {
        val along = pass.dist - t.dist
        val misfit = abs(abs(along) - walked) / (Passes.MISFIT + seconds * Passes.MISFIT_SPEED)
        val back = if (along * t.direction < 0) min(abs(along) / Passes.BACK, Passes.MAX_BACK) else 0.0
        val trend = (t.trend + along / Passes.TURN).coerceIn(-1.0, 1.0)
        val direction = if (trend >= 0.5) 1 else if (trend <= -0.5) -1 else t.direction
        val cost = t.cost * Passes.MEMORY + beside + misfit + back + if (direction < 0) Passes.BACKWARDS else 0.0
        return Track(pass.dist, pass.offset, direction, trend, cost, t)
    }

    /** Each place where the trail comes closest before going away again. */
    private fun passes(p: Point, reach: Double): List<Pass> {
        val found = mutableListOf<Pass>()
        away = Double.POSITIVE_INFINITY
        var before = Double.POSITIVE_INFINITY
        var here: Pass? = null
        fun close(after: Double) {
            val h = here ?: return
            if (h.offset <= before && h.offset < after && h.offset <= reach) found += h
            before = h.offset
        }
        for (i in 0 until samples.size - 1) {
            val a = samples[i]
            val b = samples[i + 1]
            if (a.segment != b.segment) {
                close(Double.POSITIVE_INFINITY)
                here = null
                before = Double.POSITIVE_INFINITY
                continue
            }
            val dx = b.x - a.x
            val dy = b.y - a.y
            val length = dx * dx + dy * dy
            val t = if (length > 0) (((p.x - a.x) * dx + (p.y - a.y) * dy) / length).coerceIn(0.0, 1.0) else 0.0
            val edge = Pass(a.dist + (b.dist - a.dist) * t, hypot(p.x - a.x - dx * t, p.y - a.y - dy * t))
            away = min(away, edge.offset)
            close(edge.offset)
            here = edge
        }
        close(Double.POSITIVE_INFINITY)
        return found
    }
}
