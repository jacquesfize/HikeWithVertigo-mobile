package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.hypot

/** Order of display, from the most to the least impressive. */
val EQUIPMENT_ORDER = listOf(
    Equipment.VIA_FERRATA, Equipment.LADDER, Equipment.CABLE, Equipment.ASSISTED, Equipment.BRIDGE, Equipment.ROAD_BRIDGE,
)

/** Line drawings on a 24 x 24 grid, as SVG paths to stroke. Shared by the panels and the 3D map. */
val EQUIPMENT_ICONS: Map<Equipment, String> = mapOf(
    // Carabiner, ladder, rope between two anchors, handrail, hanging footbridge, stone arch
    Equipment.VIA_FERRATA to "M7 13v3a5 5 0 0 0 10 0V8A5 5 0 0 0 7 8l4 5",
    Equipment.LADDER to "M8 3v18M16 3v18M8 7.5h8M8 12h8M8 16.5h8",
    Equipment.CABLE to "M7.5 17.5c6 0 3-11 9-11M2.5 17.5a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0-5 0M16.5 6.5a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0-5 0",
    Equipment.ASSISTED to "M3 7h18M6 7v13M12 7v13M18 7v13",
    Equipment.BRIDGE to "M4 5v14M20 5v14M2 16h20M4 6c4 7 12 7 16 0M12 11.5V16",
    Equipment.ROAD_BRIDGE to "M2 7h20M3.5 7v12M20.5 7v12M6.5 19a5.5 7 0 0 1 11 0",
)

/** One piece of equipment along the trail. Independent from the person's settings. */
data class EquipmentStretch(
    val kind: Equipment,
    /** Inclusive sample indexes. */
    val start: Int,
    val end: Int,
    val startDist: Double,
    val endDist: Double,
)

/** Groups neighbouring samples of the same kind, in walking order. */
fun equipmentStretches(samples: List<TrackSample>, metrics: List<PointMetrics>): List<EquipmentStretch> {
    val list = mutableListOf<EquipmentStretch>()
    for (kind in EQUIPMENT_ORDER) {
        val before = list.size
        metrics.forEachIndexed { i, m ->
            if (!(if (kind == Equipment.ROAD_BRIDGE) m.roadBridge else kind in m.equipment)) return@forEachIndexed
            val s = samples[i]
            val last = if (list.size > before) list.last() else null
            // One sample without a match is matching noise, not the end of a cable
            if (last != null && i - last.end <= 2 && samples[last.end].segment == s.segment) {
                list[list.lastIndex] = last.copy(end = i, endDist = s.dist)
            } else list += EquipmentStretch(kind, i, i, s.dist, s.dist)
        }
    }
    return list.sortedBy { it.start }
}

/** Marks closer than this share one place on the map, metres. */
private const val SAME_PLACE = 15.0

data class EquipmentMark(
    val kind: Equipment,
    val index: Int,
    /** Samples of the stretch. */
    val start: Int,
    val end: Int,
    /** Marks of other kinds already at this place. */
    val stack: Int,
)

/** One mark in the middle of each stretch. A bridge crossed on the way out and back is marked once. */
fun equipmentMarks(stretches: List<EquipmentStretch>, samples: List<TrackSample>): List<EquipmentMark> {
    val marks = mutableListOf<EquipmentMark>()
    for (s in stretches) {
        val middle = (s.start + s.end) / 2
        val p = samples[middle]
        val near = marks.filter { hypot(samples[it.index].x - p.x, samples[it.index].y - p.y) <= SAME_PLACE }
        if (near.any { it.kind == s.kind }) continue
        // Marks of one place share a point, so that the map can stack their icons
        marks += EquipmentMark(s.kind, near.firstOrNull()?.index ?: middle, s.start, s.end, near.size)
    }
    return marks
}
