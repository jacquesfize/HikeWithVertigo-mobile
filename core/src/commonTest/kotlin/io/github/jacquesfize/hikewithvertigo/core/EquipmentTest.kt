package io.github.jacquesfize.hikewithvertigo.core

import kotlin.test.Test
import kotlin.test.assertEquals

class EquipmentTest {
    private fun stretches(samples: List<TrackSample>, vararg at: Pair<Int, List<Equipment>>): List<EquipmentStretch> {
        val found = at.toMap()
        return equipmentStretches(samples, trekOn(samples) { _, _ -> 0.0 }.changed { i, m -> m.copy(equipment = found[i].orEmpty()) }.metrics)
    }

    @Test fun groupsSamplesByKindOverOneMissingSample() {
        val found = stretches(
            north(), 5 to listOf(Equipment.BRIDGE), 10 to listOf(Equipment.CABLE), 11 to listOf(Equipment.CABLE, Equipment.LADDER),
            13 to listOf(Equipment.CABLE), 20 to listOf(Equipment.CABLE),
        )
        assertEquals(
            listOf(
                EquipmentStretch(Equipment.BRIDGE, 5, 5, 50.0, 50.0), EquipmentStretch(Equipment.CABLE, 10, 13, 100.0, 130.0),
                EquipmentStretch(Equipment.LADDER, 11, 11, 110.0, 110.0), EquipmentStretch(Equipment.CABLE, 20, 20, 200.0, 200.0),
            ),
            found,
        )
    }

    @Test fun findsRoadBridgesApart() {
        val samples = north()
        val metrics = trekOn(samples) { _, _ -> 0.0 }.changed { i, m -> m.copy(roadBridge = i in 3..6) }.metrics
        assertEquals(listOf(EquipmentStretch(Equipment.ROAD_BRIDGE, 3, 6, 30.0, 60.0)), equipmentStretches(samples, metrics))
    }

    @Test fun neverJoinsTwoSegments() {
        val samples = north(5) + track(listOf(Point(0.0, 50.0), Point(0.0, 60.0)), 1, 40.0)
        assertEquals(2, stretches(samples, 4 to listOf(Equipment.CABLE), 5 to listOf(Equipment.CABLE)).size)
    }

    @Test fun marksABridgeCrossedTwiceOnceAndStacksKinds() {
        val out = List(20) { Point(0.0, it * 10.0) }
        val samples = track(out + out.reversed().map { Point(2.0, it.y) })
        val found = stretches(
            samples, 5 to listOf(Equipment.BRIDGE), 34 to listOf(Equipment.BRIDGE), 10 to listOf(Equipment.LADDER, Equipment.CABLE),
        )
        assertEquals(
            listOf(
                EquipmentMark(Equipment.BRIDGE, 5, 5, 5, 0), EquipmentMark(Equipment.LADDER, 10, 10, 10, 0),
                EquipmentMark(Equipment.CABLE, 10, 10, 10, 1),
            ),
            equipmentMarks(found, samples),
        )
    }

    @Test fun hasAnIconForEachKind() = assertEquals(Equipment.entries.toSet(), EQUIPMENT_ICONS.keys)
}
