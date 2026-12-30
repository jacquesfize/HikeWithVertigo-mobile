package io.github.jacquesfize.hikewithvertigo.core

/**
 * Every threshold of the detection lives here, with the values of web/src/core/config.ts.
 *
 * Published basis: body sway grows with height up to about 20 m, and anxiety up to
 * about 40 m (70 m with acrophobia): Huppert et al. 2020, PMC7718183.
 * Everything marked "own calibration" is an assumption, not a medical fact.
 */
object Analysis {
    /** Distance between two samples, metres. */
    const val STEP = 10.0
    /** Distance between two heights read beside the path, metres. */
    const val CELL = 2.0
    /** Terrain loaded for the analysis, metres. At 2 m cliffs are blunted and sections get missed. */
    const val TERRAIN_CELL = 1.4
    /** How far to look for a drop on each side, metres. */
    const val REACH = 30.0
    /** GPS tracks can be off by this much, so edges this close count as adjacent. */
    const val GPS_ERROR = 8.0
    /** Slope from which the ground counts as an edge, degrees (own calibration). */
    const val EDGE_SLOPE = 35.0
    /** Horizontal window used to measure side slope, metres. */
    const val SLOPE_WINDOW = 6.0
    /** Match OpenStreetMap paths up to this far from the track, metres. */
    const val OSM_MATCH = 15.0
    const val MAX_LENGTH_KM = 80.0
    /** Widest area a file may span, gaps between segments included. */
    const val MAX_EXTENT_KM = 150.0
}

/** From "not bothered" to "fully bothered". */
data class Ramp(val from: Double, val to: Double)

class PresetThresholds(
    val drop: Ramp, val slope: Ramp, val ridge: Ramp, val descent: Ramp, val weights: Map<FactorKey, Double>,
)

private fun weights(drop: Double, slope: Double, ridge: Double, descent: Double, equipment: Double) = mapOf(
    FactorKey.DROP to drop, FactorKey.SLOPE to slope, FactorKey.RIDGE to ridge,
    FactorKey.DESCENT to descent, FactorKey.EQUIPMENT to equipment,
)

/** Slopes: own calibration. */
val PRESETS: Map<PresetKey, PresetThresholds> = mapOf(
    PresetKey.UNEASY to PresetThresholds(
        drop = Ramp(12.0, 70.0), slope = Ramp(38.0, 65.0), ridge = Ramp(12.0, 40.0), descent = Ramp(25.0, 45.0),
        weights = weights(0.7, 0.6, 0.6, 0.3, 0.4),
    ),
    PresetKey.SENSITIVE to PresetThresholds(
        drop = Ramp(6.0, 40.0), slope = Ramp(30.0, 60.0), ridge = Ramp(8.0, 30.0), descent = Ramp(20.0, 40.0),
        weights = weights(0.8, 0.7, 0.7, 0.4, 0.6),
    ),
    PresetKey.VERY to PresetThresholds(
        drop = Ramp(3.0, 20.0), slope = Ramp(25.0, 50.0), ridge = Ramp(5.0, 20.0), descent = Ramp(15.0, 35.0),
        weights = weights(0.95, 0.85, 0.85, 0.6, 0.8),
    ),
)

fun presetSettings(key: PresetKey = PresetKey.SENSITIVE) = VertigoSettings(key, PRESETS.getValue(key).weights)

/** How the raw facts are turned into a score. All own calibration. */
object Scoring {
    /** Share of the effect left when the steep ground is at the limit of reach. */
    const val FAR_EDGE = 0.3
    /**
     * A 20 m drop down a wooded slope is not a 20 m void. Published height effects concern
     * vertical drops, so a drop counts in full from 60 degrees and only GENTLE_DROP at 35.
     */
    val STEEP = Ramp(35.0, 60.0)
    const val GENTLE_DROP = 0.35
    /** How impressive each kind is, 0-1. A plain footbridge alone stays minor. */
    val EQUIPMENT = mapOf(
        Equipment.VIA_FERRATA to 1.0, Equipment.LADDER to 0.9, Equipment.CABLE to 0.8,
        Equipment.ASSISTED to 0.6, Equipment.BRIDGE to 0.4,
    )
    /** SAC grades that imply exposed ground. */
    val SAC = mapOf(4 to 0.35, 5 to 0.6, 6 to 0.85)
    /** Reasons weaker than this, or than this share of the main one, are left out. */
    const val REASON_MIN = 0.1
    const val REASON_SHARE = 0.25
}

/** Minimum score for levels 1-4 (own calibration). */
val LEVEL_MIN = doubleArrayOf(30.0, 50.0, 70.0, 85.0)

object Sections {
    const val JOIN_GAP = 40.0
    const val MIN_LENGTH = 20.0
    const val KEEP_ANYWAY_SCORE = 70.0
}

/** ARGB by level, 0-4. Same yellow-orange-red-violet order as IGN slope maps. */
val LEVEL_COLORS = longArrayOf(0xFF1B7A8C, 0xFFF2D13C, 0xFFF08A24, 0xFFD7263D, 0xFF7A2E9E)
/** Line width multiplier by level, so colour is never the only cue. */
val LEVEL_WIDTH = doubleArrayOf(1.0, 1.4, 1.8, 2.2, 2.6)
