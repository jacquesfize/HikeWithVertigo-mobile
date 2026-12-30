package io.github.jacquesfize.hikewithvertigo.state

import io.github.jacquesfize.hikewithvertigo.core.AnalysisProgress
import io.github.jacquesfize.hikewithvertigo.core.AnalysisStep
import io.github.jacquesfize.hikewithvertigo.core.FactorKey
import io.github.jacquesfize.hikewithvertigo.core.GpxErrorCode
import io.github.jacquesfize.hikewithvertigo.core.GpxException
import io.github.jacquesfize.hikewithvertigo.core.PRESETS
import io.github.jacquesfize.hikewithvertigo.core.Ramp
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.core.Scoring
import io.github.jacquesfize.hikewithvertigo.core.Side
import io.github.jacquesfize.hikewithvertigo.core.fixtureTrek
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.min

/*
 * FAKES, to replace with :core and :data before anyone hikes with this app.
 * Whatever file is opened, they show the same invented trek, named "Fixture".
 */

/** FAKE: refuses what is clearly not a GPX, then takes a few seconds as the real one does. */
val fakeLoader = TrekLoader { gpx, onProgress ->
    if ("<gpx" !in gpx) throw GpxException(GpxErrorCode.INVALID)
    for (step in AnalysisStep.entries) for (i in 0..4) {
        onProgress(AnalysisProgress(step, i / 4.0))
        delay(120)
    }
    fixtureTrek().first
}

/** FAKE: a section disappears once nothing that makes it hard bothers the person any more. */
val fakeScorer = Scorer { _, settings ->
    val all = fixtureTrek().second
    val sections = all.sections.filter { s -> s.reasons.any { settings.weights.getValue(it.factor) > 0 } }
    val shown = { i: Int -> sections.any { i in it.start..it.end } }
    ScoredTrek(
        FloatArray(all.scores.size) { if (shown(it)) all.scores[it] else 0f },
        IntArray(all.levels.size) { if (shown(it)) all.levels[it] else 0 },
        sections,
    )
}

/** FAKE: leaves out how far the edge is and how steep the ground is. */
val fakeExplainer = Explainer { m, settings ->
    val preset = PRESETS.getValue(settings.preset)
    fun Ramp.at(v: Double) = ((v - from) / (to - from)).coerceIn(0.0, 1.0)
    val measures = listOf(
        Triple(FactorKey.DROP, max(m.dropLeft, m.dropRight), preset.drop),
        Triple(FactorKey.SLOPE, max(m.slopeLeft, m.slopeRight), preset.slope),
        Triple(FactorKey.RIDGE, min(m.dropLeft, m.dropRight), preset.ridge),
        Triple(FactorKey.DESCENT, max(0.0, -m.gradient), preset.descent),
        Triple(FactorKey.EQUIPMENT, 0.0, null),
    )
    var score = 0
    var calm = 1.0
    val factors = measures.map { (factor, value, ramp) ->
        val effect = ramp?.at(value) ?: m.equipment.maxOfOrNull { Scoring.EQUIPMENT[it] ?: 0.0 } ?: Scoring.SAC[m.sac] ?: 0.0
        val side = when (factor) {
            FactorKey.DROP -> if (m.dropLeft > m.dropRight) Side.LEFT else Side.RIGHT
            FactorKey.SLOPE -> if (m.slopeLeft > m.slopeRight) Side.LEFT else Side.RIGHT
            else -> null
        }
        FactorDetail(factor, value, side, ramp, effect, effect, settings.weights.getValue(factor), 0)
    }.sortedByDescending { it.weight * it.effect }.map {
        calm *= 1 - it.weight * it.effect
        val next = (100 * (1 - calm) + 1e-6).toInt()
        it.copy(points = next - score).also { score = next }
    }
    Explanation(factors, score)
}
