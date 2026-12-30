package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val flat = HeightAt { _, _ -> 1000.0 }
/** 40 m cliff, 5 m east of a path walking north. */
private val cliff = HeightAt { x, _ -> if (x > 5) 960.0 else 1000.0 }
private val wall = HeightAt { x, _ -> if (x > 5) 1040.0 else 1000.0 }
private val ridge = HeightAt { x, _ -> if (abs(x) > 4) 970.0 else 1000.0 }
private const val MID = 25

class MetricsTest {
    @Test fun findsNothingOnFlatGround() {
        val t = trekOn(north(), flat)
        val m = t.metrics[MID]
        assertEquals(listOf(0.0, 0.0, 0.0, 0.0, 30.0), listOf(m.dropLeft, m.dropRight, m.slopeLeft, m.gradient, m.edgeLeft))
        assertEquals(emptyList(), scoreTrek(t, presetSettings(PresetKey.VERY)).sections)
    }

    @Test fun measuresACliffOnTheRightSideOnly() {
        val t = trekOn(north(), cliff)
        val m = t.metrics[MID]
        assertTrue(m.dropRight > 36 && m.dropRight < 44)
        assertEquals(0.0, m.dropLeft)
        assertTrue(m.edgeRight <= 6)
        assertEquals(30.0, m.edgeLeft)
        val s = scoreTrek(t, presetSettings()).sections.single()
        assertEquals(Side.RIGHT, s.side)
        assertEquals(4, s.level)
        assertEquals(FactorKey.DROP, s.reasons[0].factor)
        assertEquals(Side.RIGHT, s.reasons[0].side)
    }

    @Test fun swapsSidesWhenWalkedTheOtherWay() {
        val t = trekOn(track(north().map { Point(it.x, it.y) }.reversed()), cliff)
        assertTrue(t.metrics[MID].dropLeft > 36)
        assertEquals(0.0, t.metrics[MID].dropRight)
    }

    @Test fun doesNotTurnAWallAboveThePathIntoAVoid() {
        for (offset in listOf(0.0, 3.0, -5.0)) {
            val m = trekOn(north(50, offset), wall).metrics[MID]
            assertEquals(0.0, m.dropLeft)
            assertEquals(0.0, m.dropRight)
        }
    }

    @Test fun survivesATrackThatCrossesTheFootOfAWall() {
        val t = trekOn(track(List(60) { Point(sin(it / 4.0) * 7, it * 10.0) }), wall)
        assertTrue(t.metrics.all { max(it.dropLeft, it.dropRight) < 3 })
    }

    @Test fun doesNotSeeAVoidBeyondHigherGround() {
        val t = trekOn(north()) { x, _ -> if (x > 20) 900.0 else if (x > 8) 1010.0 else 1000.0 }
        assertEquals(0.0, t.metrics[MID].dropRight)
    }

    @Test fun detectsARidge() {
        val t = trekOn(north(), ridge)
        assertTrue(min(t.metrics[MID].dropLeft, t.metrics[MID].dropRight) > 27)
        val s = scoreTrek(t, presetSettings()).sections[0]
        assertEquals(Side.BOTH, s.side)
        assertTrue(s.reasons.any { it.factor == FactorKey.RIDGE })
    }

    @Test fun measuresAUniformSlope() {
        val m = trekOn(north()) { x, _ -> 1000 - x }.metrics[MID]
        assertNear(45.0, m.slopeRight, 1.5)
        assertTrue(m.dropRight > 27 && m.dropRight <= 31)
        assertEquals(0.0, m.dropLeft)
        assertEquals(0.0, m.edgeRight)
    }

    @Test fun doesNotCallASteepWalkDownhillARidge() {
        val m = trekOn(north()) { _, y -> 1000 - 0.6 * y }.metrics[MID]
        assertNear(-31.0, m.gradient, 0.5)
        assertTrue(max(m.dropLeft, m.dropRight) < 1)
    }

    @Test fun measuresTheVoidUnderAFootbridgeFromItsDeck() {
        // A gorge 40 m deep across the trail, between y = 195 and 305
        val gorge = HeightAt { _, y -> if (y > 195 && y < 305) 460.0 else 500.0 }
        assertTrue(computeMetrics(north()) { gorge }.metrics[25].dropLeft < 1)
        val r = computeMetrics(north(), onBridge = { it in 20..30 }) { gorge }
        assertTrue(r.heights.all { abs(it - 500) < 0.01 })
        assertNear(40.0, r.metrics[25].dropLeft, 0.005)
        assertNear(40.0, r.metrics[25].dropRight, 0.005)
        assertEquals(0.0, r.metrics[25].edgeLeft)
        assertTrue(r.metrics[10].dropLeft < 1)
    }

    @Test fun findsNoVoidUnderAFootbridgeOnFlatGround() {
        val m = computeMetrics(north(), onBridge = { it == 25 }) { HeightAt { _, _ -> 500.0 } }.metrics[25]
        assertEquals(listOf(0.0, 0.0, 0.0, 0.0), listOf(m.dropLeft, m.dropRight, m.slopeLeft, m.slopeRight))
    }

    @Test fun ignoresTheMountainAboveATunnel() {
        val hill = HeightAt { x, y -> if (y > 200 && y < 300) 1080 - 2 * abs(x) else 1000.0 }
        val r = computeMetrics(north(), inTunnel = { it in 19..31 }) { hill }
        val m = r.metrics[MID]
        assertEquals(listOf(0.0, 0.0, 0.0), listOf(m.dropLeft, m.dropRight, m.gradient))
        assertEquals(1000.0, r.heights[MID])
    }

    @Test fun handlesUnknownTerrain() {
        val t = trekOn(north()) { _, _ -> Double.NaN }
        for (m in t.metrics) {
            assertTrue(listOf(m.dropLeft, m.dropRight, m.slopeLeft, m.slopeRight, m.edgeLeft, m.edgeRight, m.gradient).none { it.isNaN() })
        }
        assertEquals(emptyList(), scoreTrek(t, presetSettings(PresetKey.VERY)).sections)
        val half = trekOn(north()) { x, y -> if (y > 250) Double.NaN else cliff.at(x, y) }
        assertTrue(half.metrics[10].dropRight > 36)
    }

    @Test fun samplesGridsWithNorthAtTheTop() {
        val at = gridSampler(HeightGrid(Bounds(0.0, 0.0, 4.0, 4.0), 2, 2, floatArrayOf(10f, 20f, 30f, Float.NaN), TerrainSource.IGN))
        assertEquals(10.0, at.at(1.0, 3.0))
        assertEquals(30.0, at.at(1.0, 1.0))
        assertEquals(15.0, at.at(2.0, 3.0))
        assertTrue(at.at(3.0, 1.0).isNaN())
        assertTrue(at.at(9.0, 1.0).isNaN())
    }
}

class ScoreTest {
    private fun only(vararg weights: Pair<FactorKey, Double>, preset: PresetKey = PresetKey.SENSITIVE) =
        VertigoSettings(preset, FactorKey.entries.associateWith { 0.0 } + weights)

    @Test fun returnsNothingWithoutWeights() {
        val s = scoreTrek(trekOn(north(), ridge), only(preset = PresetKey.VERY))
        assertEquals(emptyList(), s.sections)
        assertTrue(s.scores.all { it == 0f })
    }

    @Test fun neverLowersAScoreWhenAWeightOrTheSensitivityRises() {
        val t = trekOn(north()) { x, _ -> if (x > 14) 985.0 else if (x < -6) 988.0 else 1000.0 }
        for (k in FactorKey.entries) {
            val scores = listOf(0.0, 0.25, 0.5, 0.75, 1.0).map { w ->
                scoreTrek(t, VertigoSettings(PresetKey.SENSITIVE, presetSettings().weights + (k to w))).scores[MID]
            }
            assertEquals(scores.sorted(), scores)
        }
        val by = PresetKey.entries.map { scoreTrek(t, presetSettings(it)).scores[MID] }
        assertTrue(by[0] < by[1] && by[1] < by[2])
    }

    @Test fun countsDescentOnlyWhenWalkingDown() {
        val settings = only(FactorKey.DESCENT to 1.0)
        val reason = scoreTrek(trekOn(north()) { _, y -> 1000 - 0.6 * y }, settings).sections[0].reasons.single()
        assertEquals(FactorKey.DESCENT, reason.factor)
        assertNear(31.0, reason.value, 0.5)
        assertNull(reason.side)
        assertEquals(emptyList(), scoreTrek(trekOn(north()) { _, y -> 1000 + 0.6 * y }, settings).sections)
    }

    @Test fun joinsCloseStretchesAndDropsShortMildOnes() {
        val t = trekOn(north(60), flat).changed { i, m ->
            when (i) {
                in 5..10, in 13..16, in 25..30 -> m.copy(dropLeft = 30.0, slopeLeft = 45.0, edgeLeft = 4.0)
                40 -> m.copy(dropLeft = 24.0, slopeLeft = 45.0, edgeLeft = 4.0)
                50 -> m.copy(dropLeft = 60.0, slopeLeft = 70.0, edgeLeft = 4.0)
                else -> m
            }
        }
        val s = scoreTrek(t, presetSettings())
        assertEquals(listOf("5-16", "25-30", "49-51"), s.sections.map { it.id })
        for (x in s.sections) assertTrue((x.start..x.end).all { s.levels[it] > 0 })
        assertEquals(0, s.levels[20])
    }

    @Test fun neverSpansTwoSegments() {
        val a = north(20)
        val b = track(List(20) { Point(0.0, 195 + it * 10.0) }, 1, a[19].dist)
        assertEquals(listOf("0-19", "20-39"), scoreTrek(trekOn(a + b, cliff), presetSettings()).sections.map { it.id })
    }

    @Test fun doesNotPresentSwitchbackDropsAsADropOnBothSides() {
        val t = trekOn(north(), flat).changed { i, m ->
            if (i !in 10..29) m
            else if (i % 10 < 5) m.copy(dropLeft = 45.0, slopeLeft = 60.0, edgeLeft = 2.0)
            else m.copy(dropRight = 45.0, slopeRight = 60.0, edgeRight = 2.0)
        }
        val s = scoreTrek(t, presetSettings()).sections[0]
        assertEquals(Side.BOTH, s.side)
        assertEquals(Reason(FactorKey.DROP, 45.0), s.reasons[0])
    }

    @Test fun usesEquipmentAndHighSacGrades() {
        val t = trekOn(north(), flat)
        val equipped = t.changed { i, m ->
            m.copy(equipment = if (i == 20) listOf(Equipment.CABLE) else if (i == 40) listOf(Equipment.BRIDGE) else emptyList())
        }
        val s = scoreTrek(equipped, presetSettings()).sections.single()
        assertEquals(listOf(Reason(FactorKey.EQUIPMENT, 0.0, equipment = listOf(Equipment.CABLE))), s.reasons)
        val graded = scoreTrek(t.changed { _, m -> m.copy(sac = 5) }, presetSettings()).sections[0]
        assertEquals(1, graded.level)
        assertEquals(listOf(Reason(FactorKey.EQUIPMENT, 0.0)), graded.reasons)
    }

    @Test fun explainsAPointWithWholePointsAddingUpToItsScore() {
        val t = trekOn(north(), ridge).changed { i, m -> if (i == 20) m.copy(equipment = listOf(Equipment.CABLE)) else m }
        for (key in PresetKey.entries) {
            val scores = scoreTrek(t, presetSettings(key)).scores
            for (i in listOf(10, 20, 30)) {
                val (factors, score) = explainPoint(t.metrics[i], presetSettings(key))
                // Smoothing only ever raises a score next to a higher one
                assertTrue(score <= scores[i] + 0.001)
                assertEquals(score, factors.sumOf { it.points })
            }
            assertEquals(floor(scores[20] + 0.001).toInt(), explainPoint(t.metrics[20], presetSettings(key)).score)
        }
        assertEquals(0, explainPoint(trekOn(north(), flat).metrics[20], presetSettings()).score)
    }
}
