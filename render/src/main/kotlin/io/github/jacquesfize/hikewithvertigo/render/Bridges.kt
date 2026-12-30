package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.Analysis
import io.github.jacquesfize.hikewithvertigo.core.Equipment
import io.github.jacquesfize.hikewithvertigo.core.HeightAt
import io.github.jacquesfize.hikewithvertigo.core.TrackSample
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** The trail and the bridge may be this far apart sideways, metres. */
private const val REACH = 5.0
/** Then the trail comes back to the ground over this distance, without a sudden step. */
private const val FADE = 4.0

/** Straight deck between two banks. [bankFrom] and [bankTo] are used when a view has not loaded them. */
internal data class Span(
    val x: Double, val y: Double, val heading: Direction, /** Half its length, metres. */ val half: Double,
    val bankFrom: Double, val bankTo: Double,
)

internal fun bridgeSpans(samples: List<TrackSample>, marks: List<EquipmentMark>) =
    marks.filter { it.kind == Equipment.BRIDGE || it.kind == Equipment.ROAD_BRIDGE }.map { bridgeSpan(samples, it.start, it.end) }

internal fun bridgeSpan(samples: List<TrackSample>, start: Int, end: Int): Span {
    val a = samples[start]
    val b = samples[end]
    val length = hypot(b.x - a.x, b.y - a.y)
    fun bank(i: Int, step: Int) = (samples.getOrNull(i + step)?.takeIf { it.segment == samples[i].segment } ?: samples[i]).ele
    return Span(
        (a.x + b.x) / 2, (a.y + b.y) / 2,
        if (length > 1) Direction((b.x - a.x) / length, (b.y - a.y) / length) else headingAt(samples, start, 1),
        // The bank lies somewhere before the next sample: stopping short would land in the gap
        length / 2 + Analysis.STEP, bank(start, -1), bank(end, 1),
    )
}

/**
 * Ground on which the trail is drawn. The terrain has no bridges, only the gap under them:
 * there, the trail goes straight from one bank to the other.
 */
internal fun overBridges(ground: HeightAt, spans: List<Span>): HeightAt {
    class Deck(val span: Span, val from: Double, val to: Double)
    val decks = spans.mapNotNull { s ->
        fun bank(d: Double, known: Double) = ground.at(s.x + s.heading.x * d, s.y + s.heading.y * d).let { if (it.isNaN()) known else it }
        Deck(s, bank(-s.half, s.bankFrom), bank(s.half, s.bankTo)).takeIf { !(it.from + it.to).isNaN() }
    }
    if (decks.isEmpty()) return ground
    return HeightAt { x, y ->
        var height = ground.at(x, y)
        for (d in decks) {
            val s = d.span
            val along = (x - s.x) * s.heading.x + (y - s.y) * s.heading.y
            val across = abs((y - s.y) * s.heading.x - (x - s.x) * s.heading.y)
            if (abs(along) > s.half || across > REACH + FADE) continue
            val deck = d.from + (d.to - d.from) * (along + s.half) / (2 * s.half)
            // A bump of the terrain must not hide the trail
            val share = min(1.0, (REACH + FADE - across) / FADE)
            height = if (height.isNaN()) deck else height + max(0.0, deck - height) * share
        }
        height
    }
}
