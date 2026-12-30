package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

private val KEYS = FactorKey.entries

private fun ramp(value: Double, r: Ramp) = if (value > r.from) min(1.0, (value - r.from) / (r.to - r.from)) else 0.0

/** 1 when the edge may be right beside the path given GPS error, less further away. */
private fun proximity(edge: Double): Double {
    val t = min(1.0, max(0.0, (edge - Analysis.GPS_ERROR) / (Analysis.REACH - Analysis.GPS_ERROR)))
    return 1 - (1 - Scoring.FAR_EDGE) * t
}

private fun verticality(slope: Double) = Scoring.GENTLE_DROP + (1 - Scoring.GENTLE_DROP) * ramp(slope, Scoring.STEEP)

/** 0-4. */
fun levelOf(score: Double): Int = LEVEL_MIN.count { score >= it }

/** How strongly each factor shows at one point, 0-1, before the person's weights. */
private class Effects(
    val dropLeft: Double, val dropRight: Double, val slopeLeft: Double, val slopeRight: Double,
    val ridge: Double, val descent: Double, val equipment: Double,
)

private fun effectsAt(m: PointMetrics, preset: PresetThresholds): Effects {
    val nearLeft = proximity(m.edgeLeft)
    val nearRight = proximity(m.edgeRight)
    val steepLeft = nearLeft * verticality(m.slopeLeft)
    val steepRight = nearRight * verticality(m.slopeRight)
    var equipment = Scoring.SAC[m.sac ?: 0] ?: 0.0
    for (e in m.equipment) equipment = max(equipment, Scoring.EQUIPMENT[e] ?: 0.0)
    return Effects(
        dropLeft = ramp(m.dropLeft, preset.drop) * steepLeft, dropRight = ramp(m.dropRight, preset.drop) * steepRight,
        slopeLeft = ramp(m.slopeLeft, preset.slope) * nearLeft, slopeRight = ramp(m.slopeRight, preset.slope) * nearRight,
        ridge = ramp(min(m.dropLeft, m.dropRight), preset.ridge) * min(steepLeft, steepRight),
        descent = ramp(-m.gradient, preset.descent),
        equipment = equipment,
    )
}

data class FactorDetail(
    val factor: FactorKey,
    /** Metres for drop and ridge, degrees for slope and descent, 0 for equipment. */
    val value: Double,
    /** For drop and slope, the side that counts; null when neither does. */
    val side: Side?,
    /** Where the factor starts to count and where it counts in full. Null for equipment. */
    val ramp: Ramp?,
    /** 0-1, what the measure alone would give before distance and steepness reduce it. */
    val full: Double,
    /** 0-1, how strongly the factor shows here. */
    val effect: Double,
    val weight: Double,
    /** Whole points brought to the score. They add up to it exactly. */
    val points: Int,
)

/** [factors]: the strongest first. */
data class PointExplanation(val factors: List<FactorDetail>, val score: Int)

/** The score of one point, step by step, strongest factor first. Same formulas as [scoreTrek]. */
fun explainPoint(m: PointMetrics, settings: VertigoSettings): PointExplanation {
    val preset = PRESETS.getValue(settings.preset)
    val effects = effectsAt(m, preset)
    fun sided(factor: FactorKey, l: Double, r: Double, left: Double, right: Double, ramp: Ramp): FactorDetail {
        val onLeft = if (l == r) left >= right else l > r
        val value = if (onLeft) left else right
        val side = if (!(value > 0)) null else if (onLeft) Side.LEFT else Side.RIGHT
        return FactorDetail(factor, value, side, ramp, ramp(value, ramp), max(l, r), settings.weights.getValue(factor), 0)
    }
    fun plain(factor: FactorKey, value: Double, ramp: Ramp?, full: Double, effect: Double) =
        FactorDetail(factor, value, null, ramp, full, effect, settings.weights.getValue(factor), 0)

    val lower = min(m.dropLeft, m.dropRight)
    val details = listOf(
        sided(FactorKey.DROP, effects.dropLeft, effects.dropRight, m.dropLeft, m.dropRight, preset.drop),
        sided(FactorKey.SLOPE, effects.slopeLeft, effects.slopeRight, m.slopeLeft, m.slopeRight, preset.slope),
        plain(FactorKey.RIDGE, lower, preset.ridge, ramp(lower, preset.ridge), effects.ridge),
        plain(FactorKey.DESCENT, max(0.0, -m.gradient), preset.descent, effects.descent, effects.descent),
        plain(FactorKey.EQUIPMENT, 0.0, null, effects.equipment, effects.equipment),
    )
    fun part(d: FactorDetail) = min(1.0, max(0.0, d.weight * d.effect))
    var calm = 1.0
    var score = 0
    // The sort is stable: equal factors keep their order
    val factors = details.sortedByDescending(::part).map { d ->
        calm *= 1 - part(d)
        // Rounded down like the levels: 69.9 is not yet the level that starts at 70
        val next = floor(100 * (1 - calm) + 1e-6).toInt()
        val points = next - score
        score = next
        d.copy(points = points)
    }
    return PointExplanation(factors, score)
}

/** Pure and fast: runs on every slider move. */
fun scoreTrek(trek: TrekAnalysis, settings: VertigoSettings): ScoredTrek = Scorer(trek, settings).run()

/** Works on 32-bit floats where the web app does, so that both give the same scores to the last digit. */
private class Scorer(trek: TrekAnalysis, settings: VertigoSettings) {
    private val samples = trek.samples
    private val metrics = trek.metrics
    private val n = samples.size
    private val preset = PRESETS.getValue(settings.preset)
    private val weights = DoubleArray(KEYS.size) { settings.weights.getValue(KEYS[it]) }

    /** By factor, then by sample. */
    private val parts = Array(KEYS.size) { FloatArray(n) }
    /** Drop and slope effect on each side, to tell which side matters. */
    private val left = FloatArray(n)
    private val right = FloatArray(n)
    private val scores = FloatArray(n)

    private fun part(k: FactorKey) = parts[k.ordinal]

    fun run(): ScoredTrek {
        val drop = weights[FactorKey.DROP.ordinal]
        val slope = weights[FactorKey.SLOPE.ordinal]
        val raw = FloatArray(n)
        for (i in 0..<n) {
            val e = effectsAt(metrics[i], preset)
            left[i] = (drop * e.dropLeft + slope * e.slopeLeft).toFloat()
            right[i] = (drop * e.dropRight + slope * e.slopeRight).toFloat()
            part(FactorKey.DROP)[i] = (drop * max(e.dropLeft, e.dropRight)).toFloat()
            part(FactorKey.SLOPE)[i] = (slope * max(e.slopeLeft, e.slopeRight)).toFloat()
            part(FactorKey.RIDGE)[i] = (weights[FactorKey.RIDGE.ordinal] * e.ridge).toFloat()
            part(FactorKey.DESCENT)[i] = (weights[FactorKey.DESCENT.ordinal] * e.descent).toFloat()
            part(FactorKey.EQUIPMENT)[i] = (weights[FactorKey.EQUIPMENT.ordinal] * e.equipment).toFloat()
            var calm = 1.0
            for (p in parts) calm *= 1 - min(1.0, max(0.0, p[i].toDouble()))
            raw[i] = (100 * (1 - calm)).toFloat()
        }

        val levels = IntArray(n)
        val sections = mutableListOf<Section>()
        for (range in segmentRanges(samples)) {
            val first = range.first
            val last = range.last
            // Fills short dips; a narrow peak keeps its full height
            for (i in range) {
                val here = raw[i].toDouble()
                val mean = (raw[max(first, i - 1)].toDouble() + 2 * here + raw[min(last, i + 1)].toDouble()) / 4
                scores[i] = max(here, mean).toFloat()
            }
            for (span in spans(range)) {
                val a = span.first
                val b = span.last
                var peak = a
                var equipped = false
                for (i in span) {
                    if (scores[i] > scores[peak]) peak = i
                    if (metrics[i].equipment.isNotEmpty() && part(FactorKey.EQUIPMENT)[i] > 0) equipped = true
                }
                val length = samples[b].dist - samples[a].dist
                if (length < Sections.MIN_LENGTH && scores[peak].toDouble() < Sections.KEEP_ANYWAY_SCORE && !equipped) continue
                // A lone point still needs some length to be drawn and walked
                val start = if (a == b) max(first, a - 1) else a
                val end = if (a == b) min(last, b + 1) else b
                sections += describe(start, end, peak)
                for (i in start..end) levels[i] = max(1, levelOf(scores[i].toDouble()))
            }
        }
        return ScoredTrek(scores, levels, sections)
    }

    /** Stretches above the lowest level, joined over short gaps. */
    private fun spans(range: IntRange): List<IntRange> {
        val spans = mutableListOf<IntRange>()
        for (i in range) {
            if (scores[i].toDouble() < LEVEL_MIN[0]) continue
            val open = spans.lastOrNull()
            if (open != null && samples[i].dist - samples[open.last].dist < Sections.JOIN_GAP) spans[spans.lastIndex] = open.first..i
            else spans += i..i
        }
        return spans
    }

    private fun describe(start: Int, end: Int, peak: Int): Section {
        val strength = FloatArray(KEYS.size) { parts[it][start] }
        val equipment = LinkedHashSet<Equipment>()
        var sumLeft = 0.0
        var sumRight = 0.0
        var together = 0.0
        var dropLeft = 0.0
        var dropRight = 0.0
        var slopeLeft = 0.0
        var slopeRight = 0.0
        var ridge = 0.0
        var descent = 0.0
        for (i in start..end) {
            val m = metrics[i]
            for (k in strength.indices) if (parts[k][i] > strength[k]) strength[k] = parts[k][i]
            equipment += m.equipment
            sumLeft += left[i].toDouble()
            sumRight += right[i].toDouble()
            together += min(left[i], right[i]).toDouble()
            dropLeft = max(dropLeft, m.dropLeft)
            dropRight = max(dropRight, m.dropRight)
            slopeLeft = max(slopeLeft, m.slopeLeft)
            slopeRight = max(slopeRight, m.slopeRight)
            ridge = max(ridge, min(m.dropLeft, m.dropRight))
            descent = max(descent, -m.gradient)
        }
        if (sumLeft + sumRight == 0.0) {
            sumLeft = dropLeft
            sumRight = dropRight
        }
        val side = if (min(sumLeft, sumRight) >= 0.4 * max(sumLeft, sumRight)) Side.BOTH else if (sumLeft > sumRight) Side.LEFT else Side.RIGHT
        // On switchbacks the void changes sides: claiming "both sides" for one drop would be false
        val at = if (side != Side.BOTH || together >= 0.25 * min(sumLeft, sumRight)) side else null
        fun pick(l: Double, r: Double) = when (side) {
            Side.LEFT -> l
            Side.RIGHT -> r
            Side.BOTH -> max(l, r)
        }
        fun reason(k: FactorKey) = when (k) {
            FactorKey.DROP -> Reason(k, pick(dropLeft, dropRight), at)
            FactorKey.SLOPE -> Reason(k, pick(slopeLeft, slopeRight), at)
            FactorKey.RIDGE -> Reason(k, ridge, Side.BOTH)
            FactorKey.DESCENT -> Reason(k, descent)
            // Without a list, the reason is the SAC grade alone
            FactorKey.EQUIPMENT -> Reason(k, 0.0, equipment = equipment.toList().ifEmpty { null })
        }
        fun strengthOf(k: FactorKey) = strength[k.ordinal].toDouble()
        val ranked = KEYS.sortedByDescending(::strengthOf)
        val top = strengthOf(ranked[0])
        val reasons = ranked
            .filter { k ->
                val s = strengthOf(k)
                s > 0 && (k == ranked[0] || (s >= Scoring.REASON_MIN && s >= Scoring.REASON_SHARE * top))
            }
            .map(::reason)
        val peakScore = scores[peak].toDouble()
        return Section(
            id = "$start-$end", start = start, end = end,
            startDist = samples[start].dist, endDist = samples[end].dist,
            length = samples[end].dist - samples[start].dist,
            level = max(1, levelOf(peakScore)),
            peakScore = peakScore, peak = peak, maxDrop = max(dropLeft, dropRight), side = side, reasons = reasons,
        )
    }
}
