package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.max
import kotlin.math.min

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

/** Everything the views can load for these sections, each area once. */
fun allAreas(trek: TrekAnalysis, sections: List<Section>): List<Area> =
    (listOf(overviewArea(trek)) + sections.flatMap { s ->
        val peak = trek.samples[s.peak]
        listOf(sectionArea(trek, s), surroundingsArea(peak.x, peak.y))
    }).distinct()
