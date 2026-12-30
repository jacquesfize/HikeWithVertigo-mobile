package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.Equipment
import io.github.jacquesfize.hikewithvertigo.core.PointMetrics
import io.github.jacquesfize.hikewithvertigo.core.TrackSample
import kotlin.math.hypot

/*
 * TO MERGE: private copy of the grouping in web/src/core/equipment.ts, which belongs in :core.
 */

/** One mark in the middle of each piece of equipment; [stack] counts the marks of other kinds at this place. */
internal class EquipmentMark(val kind: Equipment, val index: Int, val start: Int, val end: Int, val stack: Int)

/** Marks closer than this share one place on the map, metres. */
private const val SAME_PLACE = 15.0

internal fun equipmentMarks(samples: List<TrackSample>, metrics: List<PointMetrics>): List<EquipmentMark> {
    class Stretch(val kind: Equipment, val start: Int, var end: Int)
    val stretches = mutableListOf<Stretch>()
    for (kind in Equipment.entries) {
        var last: Stretch? = null
        metrics.forEachIndexed { i, m ->
            if (!(if (kind == Equipment.ROAD_BRIDGE) m.roadBridge else kind in m.equipment)) return@forEachIndexed
            val open = last
            // One sample without a match is matching noise, not the end of a cable
            if (open != null && i - open.end <= 2 && samples[open.end].segment == samples[i].segment) open.end = i
            else last = Stretch(kind, i, i).also(stretches::add)
        }
    }
    val marks = mutableListOf<EquipmentMark>()
    for (s in stretches.sortedBy { it.start }) {
        val middle = (s.start + s.end) / 2
        val p = samples[middle]
        val near = marks.filter { hypot(samples[it.index].x - p.x, samples[it.index].y - p.y) <= SAME_PLACE }
        // A bridge crossed on the way out and back is marked once
        if (near.any { it.kind == s.kind }) continue
        marks += EquipmentMark(s.kind, near.firstOrNull()?.index ?: middle, s.start, s.end, near.size)
    }
    return marks
}
