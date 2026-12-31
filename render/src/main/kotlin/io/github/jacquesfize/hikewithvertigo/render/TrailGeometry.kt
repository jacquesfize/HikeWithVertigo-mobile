package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.HeightAt
import io.github.jacquesfize.hikewithvertigo.core.TrackSample
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** Above the ground, metres. */
private const val LIFT = 0.3

/** The trail laid on the ground, cut in short straight pieces. Colours come apart: changing them builds nothing again. */
internal class TrailGeometry(
    /** World position of each sample, on the ground. */
    val points: List<Vec3>,
    val origin: Vec3,
    /** Per piece: both ends, as metres around the origin. */
    val pieces: FloatBuffer,
    /** First piece after each sample, plus the total at the end. */
    val starts: IntArray,
)

/** Circle laid on the ground, one stroke. [spare]: height where the ground is unknown. */
internal fun buildRing(x: Double, y: Double, radius: Double, ground: HeightAt, spare: Double): TrailGeometry {
    val count = 72
    val origin = toWorld(x, y, 0.0)
    val points = List(count + 1) {
        val px = x + radius * sin(2 * PI * it / count)
        val py = y + radius * cos(2 * PI * it / count)
        toWorld(px, py, ground.at(px, py).let { h -> if (h.isNaN()) spare else h } + LIFT)
    }
    val pieces = ByteBuffer.allocateDirect(count * 24).order(ByteOrder.nativeOrder()).asFloatBuffer()
    for (i in 0 until count) for (p in listOf(points[i], points[i + 1])) {
        pieces.put((p.x - origin.x).toFloat()).put(p.y.toFloat()).put((p.z - origin.z).toFloat())
    }
    pieces.flip()
    return TrailGeometry(points, origin, pieces, intArrayOf(0, count))
}

/** Neighbouring pieces drawn alike. */
internal class Run(val first: Int, val count: Int, val level: Int)

/** [step]: longest piece, metres, about the size of a terrain cell. */
internal fun buildTrail(samples: List<TrackSample>, ground: HeightAt, step: Double): TrailGeometry {
    // Where nothing is known, any height will do, but not NaN: the whole line would vanish
    val spare = samples.firstOrNull { !it.ele.isNaN() }?.ele ?: 0.0
    fun height(x: Double, y: Double, fallback: Double): Double {
        val h = ground.at(x, y)
        return if (!h.isNaN()) h else if (!fallback.isNaN()) fallback else spare
    }
    val points = samples.map { toWorld(it.x, it.y, height(it.x, it.y, it.ele)) }
    val origin = points.getOrNull(points.size / 2)?.copy(y = 0.0) ?: Vec3(0.0, 0.0, 0.0)

    val starts = IntArray(samples.size + 1)
    for (i in samples.indices) {
        val s = samples[i]
        val n = samples.getOrNull(i + 1)
        // Two segments are never joined
        val count = if (n == null || n.segment != s.segment) 0 else ceil(hypot(n.x - s.x, n.y - s.y) / step).toInt().coerceIn(1, 20)
        starts[i + 1] = starts[i] + count
    }
    val pieces = ByteBuffer.allocateDirect(starts.last() * 24).order(ByteOrder.nativeOrder()).asFloatBuffer()
    for (i in samples.indices) {
        val count = starts[i + 1] - starts[i]
        if (count == 0) continue
        val s = samples[i]
        val n = samples[i + 1]
        fun put(k: Int) {
            val t = k.toDouble() / count
            val x = s.x + (n.x - s.x) * t
            val y = s.y + (n.y - s.y) * t
            pieces.put((x - origin.x).toFloat()).put((height(x, y, s.ele + (n.ele - s.ele) * t) + LIFT).toFloat()).put((-y - origin.z).toFloat())
        }
        for (k in 0 until count) {
            put(k)
            put(k + 1)
        }
    }
    pieces.flip()
    return TrailGeometry(points, origin, pieces, starts)
}

/** Groups pieces of the same level, in walking order. Without levels everything is level 0. */
internal fun levelRuns(starts: IntArray, levels: IntArray?): List<Run> {
    val runs = mutableListOf<Run>()
    for (i in 0 until starts.size - 1) {
        val count = starts[i + 1] - starts[i]
        if (count == 0) continue
        // The harder end wins: a trail must never look easier than it is
        val level = if (levels == null) 0 else max(levels.getOrElse(i) { 0 }, levels.getOrElse(i + 1) { 0 })
        val last = runs.lastOrNull()
        if (last?.level == level) runs[runs.size - 1] = Run(last.first, last.count + count, level)
        else runs += Run(starts[i], count, level)
    }
    return runs
}
