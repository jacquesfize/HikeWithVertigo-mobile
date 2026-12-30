package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** The trail and the bridge may be this far apart sideways, metres. */
private const val REACH = 5.0
/** Then the trail comes back to the ground over this distance, without a sudden step. */
private const val FADE = 4.0

/** Straight deck between two banks. */
data class BridgeSpan(
    val x: Double,
    val y: Double,
    val heading: Point,
    /** Half its length, metres. */
    val half: Double,
    /** Known heights of the banks, used when a view has not loaded them. */
    val startBank: Double,
    val endBank: Double,
)

val Equipment.isBridge get() = this == Equipment.BRIDGE || this == Equipment.ROAD_BRIDGE

/** [start] and [end]: samples of the stretch, see [EquipmentStretch]. */
fun bridgeSpan(samples: List<TrackSample>, start: Int, end: Int): BridgeSpan {
    val a = samples[start]
    val b = samples[end]
    val length = hypot(b.x - a.x, b.y - a.y)
    fun bank(i: Int, step: Int) = (samples.getOrNull(i + step)?.takeIf { it.segment == samples[i].segment } ?: samples[i]).ele
    return BridgeSpan(
        x = (a.x + b.x) / 2, y = (a.y + b.y) / 2,
        heading = if (length > 1) Point((b.x - a.x) / length, (b.y - a.y) / length) else headingAt(samples, start, 1),
        // The bank lies somewhere before the next sample: stopping short would land in the gap
        half = length / 2 + Analysis.STEP,
        startBank = bank(start, -1), endBank = bank(end, 1),
    )
}

private class Deck(val span: BridgeSpan, val from: Double, val to: Double)

/**
 * Ground on which the trail is drawn. The terrain has no bridges, only the gap under them:
 * there, the trail goes straight from one bank to the other.
 */
fun overBridges(ground: HeightAt, spans: List<BridgeSpan>): HeightAt {
    val decks = spans.mapNotNull { s ->
        fun bank(d: Double, known: Double) = ground.at(s.x + s.heading.x * d, s.y + s.heading.y * d).let { if (it.isNaN()) known else it }
        val from = bank(-s.half, s.startBank)
        val to = bank(s.half, s.endBank)
        if ((from + to).isNaN()) null else Deck(s, from, to)
    }
    if (decks.isEmpty()) return ground
    return HeightAt { x, y ->
        var height = ground.at(x, y)
        for (deck in decks) {
            val s = deck.span
            val along = (x - s.x) * s.heading.x + (y - s.y) * s.heading.y
            val across = abs((y - s.y) * s.heading.x - (x - s.x) * s.heading.y)
            if (abs(along) > s.half || across > REACH + FADE) continue
            val level = deck.from + ((deck.to - deck.from) * (along + s.half)) / (2 * s.half)
            // A bump of the terrain must not hide the trail
            val share = min(1.0, (REACH + FADE - across) / FADE)
            height = if (height.isNaN()) level else height + max(0.0, level - height) * share
        }
        height
    }
}
