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

/** Trees, bushes and rocks of the 3D views. Scenery only, never part of a score. All own calibration. */
object Plants {
    /** Cell of the tree heights, metres: the one of the analysis, since a crown is at least twice as wide. */
    const val CELL = 1.4
    /** Zoom of the ground cover tiles: about 0.8 m per pixel. */
    const val COVER_ZOOM = 17
    /** Lower ones are no trees yet; higher ones are cliffs, which confuse the survey. Metres. */
    val TREE = 2.0..45.0
    /** Heights where the survey has not been published yet, metres. */
    const val USUAL_CONIFER = 14.0
    const val USUAL_BROADLEAF = 12.0
    /** Cells between two trees there, between two bushes, and between two rocks. */
    const val TREE_STEP = 4
    const val SHRUB_STEP = 2
    const val ROCK_STEP = 6
    /** Share of these places that get one. */
    const val TREES = 0.8
    const val SHRUBS = 0.6
    const val ROCKS = 0.35
    /** Kept free on each side of the trail, up to the trunk and up to the leaves, metres. */
    const val CLEAR = 2.5
    const val CLEAR_LEAVES = 1.0
    /** Most of them in one view. Those far from the trail go first. */
    const val MOST = 8_000
    /** The same when trees are also shown far around a walk. */
    const val MOST_WOODS = 20_000
}

/** Position on the trail and alerts during a hike. The web app has neither: all own calibration. */
object Following {
    /**
     * Between two positions during a hike, milliseconds. A walker covers about 6 m in that time and a runner 15 m, little
     * beside [ALERT_DISTANCE]; asking every second would wake the phone five times more for nothing.
     */
    const val INTERVAL = 5_000L
    /** The same while the map is on screen, where a slower dot looks stuck. */
    const val SCREEN_INTERVAL = 2_000L
    /** Phones give this 68 % radius, metres. Above it, a position could be on another bend: usual under trees is 10 to 30. */
    const val MAX_ACCURACY = 40.0
    /** Android may first hand out an old position: it says nothing about now. Milliseconds. */
    const val MAX_AGE = 15_000L
    /** Without a usable position for this long, say so. At walking pace that is 55 m, less than [ALERT_DISTANCE]. Milliseconds. */
    const val SILENCE = 45_000L
    /** The first position takes longer: satellites have to be found, which often needs a minute. Milliseconds. */
    const val FIRST_SILENCE = 120_000L
    /** Usable positions in a row before saying that the signal is back: a single one is often followed by nothing. */
    const val FIXES_BACK = 3

    /** Off the trail beyond this plus the accuracy, metres. The recorded trail itself may be 10 to 15 m away from the path. */
    const val OFF_TRAIL = 40.0
    /** Back on it below this plus the accuracy: a clear step, or someone walking beside the path would get both in turn. */
    const val ON_TRAIL = 25.0
    /** Positions in a row before believing it: a reflection on a cliff rarely lasts 20 s. */
    const val FIXES_OFF = 4

    /** Before a section, metres along the trail: over a minute to stop, breathe and choose. */
    const val ALERT_DISTANCE = 100.0
    val ALERT_DISTANCES = listOf(50.0, 100.0, 200.0)
    /** A section can be announced again once this much further than the alert distance, metres: more than a pause nearby moves. */
    const val REARM = 60.0

    /** Pace assumed when smoothing, m/s. Higher follows faster, lower is steadier. */
    const val PACE = 2.0
    /** No one on foot is faster, m/s, even running down: beyond this a position is an error. */
    const val TOP_SPEED = 8.0
    /** As many errors in a row are the truth: the earlier position was wrong. */
    const val STRAYS = 3
}

/**
 * Choice between the places where the trail passes near a position. Each keeps a cost: how badly it explains the walk
 * so far. The unit is the one of a likelihood: 1 is a slight doubt, 5 nearly a certainty. Own calibration, by simulated walks.
 */
internal object Passes {
    /** Share of the past cost that remains at each position: about ten positions, 50 s, are remembered. */
    const val MEMORY = 0.9
    /** Largest cost of being beside the line: one bad position must not decide alone. */
    const val MAX_BESIDE = 8.0
    /** Difference between metres walked and metres along the trail that costs 1, for positions close in time. */
    const val MISFIT = 20.0
    /** After a time without position, any distance a walker may have covered is allowed, m/s. */
    const val MISFIT_SPEED = 2.5
    /** Going back on one's steps: metres that cost 1, and the most it costs. */
    const val BACK = 8.0
    const val MAX_BACK = 3.0
    /** Following the trail backwards, at each position: possible, but less usual. */
    const val BACKWARDS = 0.2
    /** At the start of a loop or of a return trip, the first pass is more likely than the last. */
    const val LATE_START = 0.5
    /** Jumping to another part of the trail, as after a shortcut. */
    const val JUMP = 10.0
    /** Another pass must be better by this much: two passes on the same path must not alternate by a hair. */
    const val SWITCH = 2.0
    /** Passes worse than this are no longer followed. */
    const val GIVE_UP = 18.0
    /** The direction is known after half of this, metres, and changes after one and a half: more than GPS noise. */
    const val TURN = 20.0
}
