package io.github.jacquesfize.hikewithvertigo.state

import io.github.jacquesfize.hikewithvertigo.core.Equipment
import io.github.jacquesfize.hikewithvertigo.core.PointMetrics
import io.github.jacquesfize.hikewithvertigo.core.TrackSample

/*
 * Private copy of web/src/core/equipment.ts, until :core has its own.
 */

/** One piece of equipment along the trail. Independent from the person's settings. */
internal data class EquipmentStretch(
    val kind: Equipment,
    /** Inclusive sample indexes. */
    val start: Int,
    val end: Int,
    val startDist: Double,
    val endDist: Double,
) {
    val middle get() = (start + end) / 2
}

/** Groups neighbouring samples of the same kind, in walking order. */
internal fun equipmentStretches(samples: List<TrackSample>, metrics: List<PointMetrics>): List<EquipmentStretch> {
    val list = mutableListOf<EquipmentStretch>()
    // The enum goes from the most to the least impressive, the order of display
    for (kind in Equipment.entries) {
        var last: EquipmentStretch? = null
        metrics.forEachIndexed { i, m ->
            if (!(if (kind == Equipment.ROAD_BRIDGE) m.roadBridge else kind in m.equipment)) return@forEachIndexed
            val s = samples[i]
            val open = last
            // One sample without a match is matching noise, not the end of a cable
            if (open != null && i - open.end <= 2 && samples[open.end].segment == s.segment) {
                last = open.copy(end = i, endDist = s.dist)
                list[list.lastIndex] = last
            } else {
                last = EquipmentStretch(kind, i, i, s.dist, s.dist)
                list += last
            }
        }
    }
    return list.sortedBy { it.start }
}
