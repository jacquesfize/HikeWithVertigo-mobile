package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * Areas the 3D views load. Shared with offline saving, which must ask for exactly the
 * same ones.
 */
data class Area(val bounds: Bounds, val cell: Double)

private const val PADDING = 150.0
private const val MAX_SIDE = 1000.0
/** IGN LiDAR holds real detail down to this size, metres. */
private const val FINEST = 0.5
/** Cells per side. The web app's value for phones, which get a lighter mesh. */
private const val SECTION_SIDE = 500
private const val OVERVIEW_SIDE = 340
/** Coarse landscape around the block, only for the eye-level view. */
const val SURROUNDINGS = 2500.0
private const val SURROUNDINGS_SIDE = 420
/** Block loaded when walking on, past the first one: side and smallest cell, metres. Lighter, as it is built during the walk. */
private const val STRETCH = 450.0
private const val STRETCH_CELL = 0.75

/** Sharp map around the walker: its side, metres, and samples between two places where it may be centred. */
private const val CLOSE_SIDE = 400.0
private const val CLOSE_STEP = 10
/** From this side on, one picture of the whole block is coarser than the photos of IGN, metres. */
private const val COARSE_SIDE = 500.0
/** Trees are shown this far past the block of the walk, as long as the whole stays below the longest side, metres. */
private const val WOODS = 400.0
private const val WOODS_SIDE = 1400.0

fun overviewArea(trek: TrekAnalysis): Area {
    val bounds = trek.bounds.pad(min(max(trek.bounds.longestSide * 0.15, 300.0), 1500.0))
    return Area(bounds, max(bounds.longestSide / OVERVIEW_SIDE, 4.0))
}

/** Box around the section, or around its worst point when it is very long. */
fun sectionArea(trek: TrekAnalysis, section: Section): Area {
    val peak = trek.samples[section.peak]
    val bounds = trackBounds(trek.samples.subList(section.start, section.end + 1)).pad(PADDING).crop(Point(peak.x, peak.y), MAX_SIDE)
    return Area(bounds, max(FINEST, bounds.longestSide / SECTION_SIDE))
}

private fun around(x: Double, y: Double, by: Double) = Bounds(x, y, x, y).pad(by)

/** Box around a point of the trail, for a walk that has left the area of its section. */
fun stretchArea(x: Double, y: Double) = Area(around(x, y, STRETCH / 2), max(STRETCH_CELL, STRETCH / SECTION_SIDE))

fun surroundingsArea(x: Double, y: Double) = Area(around(x, y, SURROUNDINGS), SURROUNDINGS * 2 / SURROUNDINGS_SIDE)

/** Wider area where the walk shows trees, but nothing lower: bushes and rocks are too small to be seen from there. Never saved for offline use. */
fun woodsArea(block: Bounds): Bounds = block.pad(((WOODS_SIDE - block.longestSide) / 2).coerceIn(0.0, WOODS))

/** Whether a sharp map around the walker shows more than the picture of the whole block. The plan of IGN always does: its writing is too coarse up close. */
fun closeMapHelps(layer: MapLayer, block: Bounds) = layer == MapLayer.IGN || block.longestSide > COARSE_SIDE

/** The sample at the centre of the sharp map that serves sample [i]. Few places, so that saving a hike can ask for the same ones. */
fun closeMapCentre(samples: List<TrackSample>, i: Int): Int {
    var at = ((i.toDouble() / CLOSE_STEP).roundToInt() * CLOSE_STEP).coerceAtMost(samples.lastIndex)
    // Past a gap of the recording the trail may go on far away
    while (samples[at].segment != samples[i].segment) at += (i - at).sign
    return at
}

fun closeMapBounds(centre: TrackSample): Bounds = around(centre.x, centre.y, CLOSE_SIDE / 2)

/** The sharp maps a walk over this block may show. */
fun closeMaps(trek: TrekAnalysis, block: Bounds): List<Bounds> = trek.samples.indices
    .filter { i -> trek.samples[i].let { it.x in block.minX..block.maxX && it.y in block.minY..block.maxY } }
    .map { closeMapCentre(trek.samples, it) }.distinct().map { closeMapBounds(trek.samples[it]) }

/** Everything the views can load for these sections, each area once. */
fun allAreas(trek: TrekAnalysis, sections: List<Section>): List<Area> =
    (listOf(overviewArea(trek)) + sections.flatMap { s ->
        val peak = trek.samples[s.peak]
        listOf(sectionArea(trek, s), surroundingsArea(peak.x, peak.y))
    }).distinct()
