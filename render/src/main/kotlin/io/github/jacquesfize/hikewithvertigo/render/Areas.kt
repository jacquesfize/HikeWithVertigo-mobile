package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.Point
import io.github.jacquesfize.hikewithvertigo.core.Section
import io.github.jacquesfize.hikewithvertigo.core.TrekAnalysis
import io.github.jacquesfize.hikewithvertigo.core.crop
import io.github.jacquesfize.hikewithvertigo.core.longestSide
import io.github.jacquesfize.hikewithvertigo.core.pad
import kotlin.math.max

/*
 * TO MERGE: private copy of web/src/three/areas.ts with the values for phones. :core gets its own port, to be
 * shared with offline saving, which must ask for exactly the same areas. Delete this file then.
 */

internal class Area(val bounds: Bounds, val cell: Double)

private const val PADDING = 150.0
private const val MAX_SIDE = 1000.0
/** IGN LiDAR holds real detail down to this size, metres. */
private const val FINEST = 0.5
private const val SECTION_SIDE = 500
private const val OVERVIEW_SIDE = 340

internal fun overviewArea(trek: TrekAnalysis): Area {
    val bounds = trek.bounds.pad((trek.bounds.longestSide * 0.15).coerceIn(300.0, 1500.0))
    return Area(bounds, max(bounds.longestSide / OVERVIEW_SIDE, 4.0))
}

/** Box around the section, or around its worst point when it is very long. */
internal fun sectionArea(trek: TrekAnalysis, section: Section): Area {
    val part = trek.samples.subList(section.start, section.end + 1)
    val box = Bounds(part.minOf { it.x }, part.minOf { it.y }, part.maxOf { it.x }, part.maxOf { it.y })
    val peak = trek.samples[section.peak]
    val bounds = box.pad(PADDING).crop(Point(peak.x, peak.y), MAX_SIDE)
    return Area(bounds, max(FINEST, bounds.longestSide / SECTION_SIDE))
}
