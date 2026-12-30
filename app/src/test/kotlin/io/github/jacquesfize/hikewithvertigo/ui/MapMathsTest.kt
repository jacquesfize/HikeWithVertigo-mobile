package io.github.jacquesfize.hikewithvertigo.ui

import io.github.jacquesfize.hikewithvertigo.core.fixtureTrek
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ported from web/src/components/labels.test.ts. */
class LabelsTest {
    private val area = LabelArea(0f, 0f, 400f, 300f)
    private fun label(id: String, x: Float, y: Float, pinned: Boolean = false, full: LabelSize = LabelSize(120f, 40f)) =
        LabelItem(id, x, y, full, LabelSize(40f, 26f), pinned)
    private fun mark(n: Int, x: Float, y: Float, level: Int = 2, selected: Boolean = false, full: LabelSize = LabelSize(120f, 26f)) =
        Mark("s$n", n, x, y, level, level * 20.0 + 10, selected, full)
    private fun numbers(marks: List<Mark>) = groupMarks(marks).map { g -> g.marks.map { it.n } }
    private val short = { _: Group -> LabelSize(60f, 26f) }

    @Test fun keepsEveryLabelInsideAndApart() {
        val boxes = placeLabels(
            listOf(label("a", 200f, 150f), label("b", 205f, 150f), label("c", 210f, 155f), label("d", 395f, 5f), label("e", 200f, 152f)), area,
        ).values.toList()
        assertEquals(5, boxes.size)
        for ((i, a) in boxes.withIndex()) {
            assertTrue(a.x >= 0 && a.y >= 0 && a.x + a.width <= 400 && a.y + a.height <= 300)
            for (b in boxes.drop(i + 1)) assertTrue(a.x + a.width <= b.x || b.x + b.width <= a.x || a.y + a.height <= b.y || b.y + b.height <= a.y)
        }
    }

    @Test fun shortensALabelBeforeGivingItUp() {
        val placed = placeLabels(listOf(label("a", 65f, 64f), label("b", 65f, 64f)), LabelArea(0f, 0f, 130f, 100f))
        assertEquals(listOf(false, true), listOf("a", "b").map { placed.getValue(it).compact })
    }

    @Test fun alwaysShowsTheChosenSection() {
        val box = placeLabels(listOf(label("a", -500f, 900f, pinned = true)), area).getValue("a")
        assertEquals(LabelBox(0f, 260f, 120f, 40f), box)
        // Even with less room than it needs, without failing
        assertEquals(1, placeLabels(listOf(label("a", 5f, 5f, pinned = true)), LabelArea(0f, 0f, 50f, 20f)).size)
    }

    @Test fun leavesTheTrailVisibleWhenThereIsRoomElsewhere() {
        val trail = List(20) { Place(200f, 150f - it * 7) }
        val box = placeLabels(listOf(label("a", 200f, 150f)), area, trail).getValue("a")
        assertFalse(trail.any { it.x > box.x && it.x < box.x + box.width && it.y > box.y && it.y < box.y + box.height })
    }

    @Test fun groupsNeighboursAndSeparatesThemOnceZoomedIn() {
        fun at(zoom: Float) = listOf(mark(1, 0f, 0f), mark(2, 20 * zoom, 0f), mark(3, 30 * zoom, 0f), mark(4, 200 * zoom, 0f))
        assertEquals(listOf(listOf(1, 2, 3), listOf(4)), numbers(at(1f)))
        assertEquals(listOf(listOf(1), listOf(2), listOf(3), listOf(4)), numbers(at(6f)))
    }

    @Test fun showsTheHardestLevelOfAGroupAtItsPlace() {
        val group = groupMarks(listOf(mark(1, 0f, 0f, 1), mark(2, 10f, 5f, 4), mark(3, 20f, 0f, 2))).single()
        assertEquals(Triple(4, 10f, 5f), Triple(group.level, group.x, group.y))
    }

    @Test fun neverGroupsTheChosenSectionNorOverAHiddenOne() = assertEquals(
        listOf(listOf(1), listOf(2), listOf(3), listOf(5, 6)),
        numbers(listOf(mark(1, 0f, 0f), mark(2, 5f, 0f, selected = true), mark(3, 10f, 0f), mark(5, 15f, 0f), mark(6, 20f, 0f))),
    )

    @Test fun writesOnlyTheHardestInFullAndLosesNoneInACrowd() {
        val marks = List(26) { i -> mark(i + 1, (200 + 150 * cos(i / 4.0)).toFloat(), (150 + 100 * sin(i / 4.0)).toFloat(), i % 4 + 1, i == 0) }
        val labels = layoutLabels(marks, area, emptyList(), 2, short)
        assertEquals(26, labels.sumOf { it.group.marks.size })
        assertTrue(labels.count { !it.box.compact } <= 3)
        assertFalse(labels.first { it.group.selected }.box.compact)
    }

    @Test fun labelsNothingUnderAPanelExceptTheChosenSection() {
        val labels = layoutLabels(listOf(mark(1, 200f, -20f), mark(2, 200f, 150f), mark(3, 200f, 340f, selected = true)), area, emptyList(), 2, short)
        assertEquals(listOf(2, 3), labels.flatMap { l -> l.group.marks.map { it.n } }.sorted())
    }

    @Test fun neverRunsTheLineOfALabelBehindAnother() {
        val placed = placeLabels(
            listOf(label("a", 200f, 150f, true, LabelSize(390f, 60f)), label("b", 200f, 140f)), area.copy(bottom = 165f),
        )
        assertEquals(68f, placed.getValue("a").y)
        assertFalse("b" in placed)
    }

    @Test fun keepsTheOthersWhenOneFindsNoPlace() {
        val huge = LabelSize(900f, 900f)
        val labels = layoutLabels(listOf(mark(1, 60f, 60f), mark(2, 200f, 150f, full = huge), mark(3, 340f, 60f)), area, emptyList(), 0) { g ->
            if (g.marks.any { it.n == 2 }) huge else LabelSize(60f, 26f)
        }
        assertEquals(listOf(1, 3), labels.map { it.group.marks[0].n }.sorted())
    }

    @Test fun keepsAwayFromTheMapButtons() {
        val taken = LabelBox(350f, 0f, 50f, 140f)
        val box = placeLabels(listOf(label("a", 370f, 100f)), area.copy(taken = taken)).getValue("a")
        assertTrue(box.x + box.width <= taken.x || box.y >= taken.y + taken.height)
    }
}

/** Ported from web/src/components/profile.test.ts. */
class ProfileTest {
    private val samples = fixtureTrek().first.samples

    @Test fun picksRoundAxisValuesInsideTheRange() {
        assertEquals(listOf(1600.0, 1800.0, 2000.0), ticks(1434.0, 2062.0, 4.0))
        assertEquals(listOf(0.0, 0.5, 1.0, 1.5, 2.0, 2.5, 3.0), ticks(0.0, 3.0, 6.0))
        assertEquals(listOf(5.0), ticks(5.0, 5.0, 4.0))
    }

    @Test fun findsTheClosestSampleAlsoPastBothEnds() =
        assertEquals(listOf(0, 123, 124, 300), listOf(-50.0, 1234.0, 1236.0, 99999.0).map { nearestSample(samples, it) })

    @Test fun splitsASectionWhereItsLevelChanges() =
        assertEquals(listOf(Run(1, 2, 1), Run(2, 4, 4), Run(4, 5, 1)), levelRuns(intArrayOf(0, 1, 1, 4, 1, 1), 1, 5))

    @Test fun neverJoinsTwoSegments() {
        val split = samples.mapIndexed { i, s -> s.copy(segment = if (i < 100) 0 else 1) }
        assertEquals(listOf(0..99, 100..300), strokes(split, 0, 300).map { it.first()..it.last() })
        // A point without height is left out, not drawn at zero
        assertEquals(listOf(listOf(0, 2)), strokes(samples.mapIndexed { i, s -> if (i == 1) s.copy(ele = Double.NaN) else s }, 0, 2))
    }

    private fun at(ele: (Int) -> Double) =
        pinAt(samples.mapIndexed { i, s -> s.copy(ele = ele(i)) }, 150, { (it / 5).toFloat() }, { it.toFloat() }, 24f, 104f)

    @Test fun pinsStandAboveTheCurveOrHangNearTheTop() {
        val above = at { 90.0 }!!
        assertTrue(above.top + PIN < 90 && !above.hangs)
        assertEquals(300f to 90f, above.x to above.tip)
        val below = at { 30.0 }!!
        assertTrue(below.hangs && below.top > 30 && below.top + PIN <= 104)
    }

    @Test fun pinsMoveAwayFromASlopeAndSkipUnknownHeights() {
        val slope = { i: Int -> 80.0 - (i - 150) * 2 }
        assertTrue(at(slope)!!.top + PIN < slope(154))
        assertNull(at { Double.NaN })
    }
}
