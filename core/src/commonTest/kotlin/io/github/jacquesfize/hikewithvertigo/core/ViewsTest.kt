package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileTest {
    private val samples = fixtureTrek().first.samples
    private fun scales(perPixel: Double = 1.0) = object : ProfileScales {
        override fun x(dist: Double) = dist / perPixel
        override fun y(ele: Double) = ele
    }

    @Test fun picksRoundAxisValuesInsideTheRange() {
        assertEquals(listOf(1600.0, 1800.0, 2000.0), ticks(1434.0, 2062.0, 4))
        assertEquals(listOf(0.0, 0.5, 1.0, 1.5, 2.0, 2.5, 3.0), ticks(0.0, 3.0, 6))
        assertEquals(listOf(5.0), ticks(5.0, 5.0, 4))
        assertEquals(listOf(0.0, 1.0), ticks(-0.5, 1.0, 2).filter { it == 0.0 || it == 1.0 })
    }

    @Test fun findsTheClosestSampleAlsoPastBothEnds() =
        assertEquals(listOf(0, 123, 124, 300), listOf(-50.0, 1234.0, 1236.0, 99999.0).map { nearestSample(samples, it) })

    @Test fun splitsASectionWhereItsLevelChanges() =
        assertEquals(listOf(LevelRun(1, 2, 1), LevelRun(2, 4, 4), LevelRun(4, 5, 1)), levelRuns(intArrayOf(0, 1, 1, 4, 1, 1), 1, 5))

    @Test fun neverJoinsTwoSegments() {
        val split = samples.mapIndexed { i, s -> s.copy(segment = if (i < 100) 0 else 1) }
        assertEquals(2, linePath(split, 0, 300, scales()).count { it == 'M' })
        assertEquals(2, linePath(split, 0, 300, scales(), 0.0).count { it == 'Z' })
        assertEquals("M0.0 5.0L10.0 -2.5L10.0 0.0L0.0 0.0Z", linePath(
            listOf(samples[0].copy(ele = 5.0), samples[1].copy(ele = -2.5)), 0, 1, scales(), 0.0,
        ))
    }

    private fun pin(density: Double = 1.0, ele: (Int) -> Double) =
        pinAt(samples.mapIndexed { i, s -> s.copy(ele = ele(i)) }, 150, scales(5.0), 24.0, 104.0, density)

    @Test fun standsAboveTheCurveAndTouchesIt() {
        val p = assertNotNull(pin { 90.0 })
        assertTrue(p.top + PIN < 90)
        assertTrue("L300.0 90.0" in p.path)
        assertEquals(90.0 - 7 * 1.5 - 18 * 1.5, pin(1.5) { 90.0 }!!.top)
    }

    @Test fun hangsBelowNearTheTopClearOfTheSectionNumbers() {
        val p = assertNotNull(pin { 30.0 })
        assertTrue(p.top > 30 && p.top + PIN <= 104)
        assertTrue("L300.0 30.0" in p.path)
    }

    @Test fun movesAwayFromASlopeAndSkipsUnknownHeights() {
        fun slope(i: Int) = 80.0 - (i - 150) * 2
        assertTrue(pin(ele = ::slope)!!.top + PIN < slope(154))
        assertNull(pin { Double.NaN })
    }
}

class LabelsTest {
    private val area = LabelArea(0.0, 0.0, 400.0, 300.0)
    private fun label(id: String, x: Int, y: Int, pinned: Boolean = false) =
        LabelItem(id, x.toDouble(), y.toDouble(), LabelSize(120.0, 40.0), LabelSize(40.0, 26.0), pinned)
    private fun mark(n: Int, x: Double, y: Double, level: Int = 2, selected: Boolean = false) =
        LabelMark("s$n", n, x, y, level, level * 20.0 + 10, selected, LabelSize(120.0, 26.0))
    private fun mark(n: Int, x: Int, y: Int, level: Int = 2, selected: Boolean = false) = mark(n, x.toDouble(), y.toDouble(), level, selected)
    private fun numbers(marks: List<LabelMark>, density: Double = 1.0) = groupMarks(marks, density).map { g -> g.marks.map { it.n } }
    private val small = { _: LabelGroup -> LabelSize(60.0, 26.0) }

    @Test fun keepsEveryLabelInsideAndApartFromTheOthers() {
        val boxes = placeLabels(listOf(label("a", 200, 150), label("b", 205, 150), label("c", 210, 155), label("d", 395, 5), label("e", 200, 152)), area)
            .values.map { it.box }
        assertEquals(5, boxes.size)
        boxes.forEachIndexed { i, a ->
            assertTrue(a.x >= 0 && a.y >= 0 && a.x + a.width <= 400 && a.y + a.height <= 300)
            for (b in boxes.drop(i + 1)) {
                assertTrue(a.x + a.width <= b.x || b.x + b.width <= a.x || a.y + a.height <= b.y || b.y + b.height <= a.y)
            }
        }
    }

    @Test fun shortensALabelBeforeGivingItUp() {
        val placed = placeLabels(listOf(label("a", 65, 64), label("b", 65, 64)), LabelArea(0.0, 0.0, 130.0, 100.0))
        assertFalse(placed.getValue("a").compact)
        assertTrue(placed.getValue("b").compact)
    }

    @Test fun alwaysShowsTheChosenSectionPushedBackInside() = assertEquals(
        PlacedLabel(LabelBox(0.0, 260.0, 120.0, 40.0), false), placeLabels(listOf(label("a", -500, 900, true)), area)["a"],
    )

    @Test fun leavesTheTrailVisibleWhenThereIsRoomElsewhere() {
        val trail = List(20) { Point(200.0, 150.0 - it * 7) }
        val b = placeLabels(listOf(label("a", 200, 150)), area, trail).getValue("a").box
        assertTrue(trail.none { it.x > b.x && it.x < b.x + b.width && it.y > b.y && it.y < b.y + b.height })
    }

    @Test fun groupsNeighboursAndSeparatesThemOnceZoomedIn() {
        fun at(zoom: Int) = listOf(mark(1, 0, 0), mark(2, 20 * zoom, 0), mark(3, 30 * zoom, 0), mark(4, 200 * zoom, 0))
        assertEquals(listOf(listOf(1, 2, 3), listOf(4)), numbers(at(1)))
        assertEquals(listOf(listOf(1), listOf(2), listOf(3), listOf(4)), numbers(at(6)))
        // The same view on a sharper screen
        assertEquals(listOf(listOf(1, 2, 3), listOf(4)), numbers(at(3), 3.0))
        assertEquals(emptyList(), numbers(emptyList()))
    }

    @Test fun showsTheHardestLevelOfAGroup() {
        val g = groupMarks(listOf(mark(1, 0, 0, 1), mark(2, 10, 5, 4), mark(3, 20, 0, 2))).single()
        assertEquals(listOf<Any>(4, 10.0, 5.0), listOf<Any>(g.level, g.x, g.y))
    }

    @Test fun neverGroupsTheChosenSectionNorOverAHiddenOne() = assertEquals(
        listOf(listOf(1), listOf(2), listOf(3), listOf(5, 6)),
        numbers(listOf(mark(1, 0, 0), mark(2, 5, 0, 2, true), mark(3, 10, 0), mark(5, 15, 0), mark(6, 20, 0))),
    )

    @Test fun losesNoSectionInACrowd() {
        val marks = List(26) { mark(it + 1, 200 + 150 * cos(it / 4.0), 150 + 100 * sin(it / 4.0), it % 4 + 1, it == 0) }
        val labels = layoutLabels(marks, area, emptyList(), 2, shortSize = small)
        assertEquals(26, labels.sumOf { it.group.marks.size })
        assertTrue(labels.count { !it.label.compact } <= 3)
        assertFalse(labels.first { it.group.selected }.label.compact)
        assertEquals(emptyList(), layoutLabels(emptyList(), area, emptyList(), 2, shortSize = small))
    }

    @Test fun labelsNothingUnderAPanelExceptTheChosenSection() {
        val labels = layoutLabels(listOf(mark(1, 200, -20), mark(2, 200, 150), mark(3, 200, 340, 2, true)), area, emptyList(), 2, shortSize = small)
        assertEquals(listOf(2, 3), labels.flatMap { l -> l.group.marks.map { it.n } }.sorted())
    }

    @Test fun neverRunsTheLineOfALabelBehindAnotherOne() {
        // Room is left only above the first label, out of reach for a place below it
        val wide = label("a", 200, 150, true).copy(full = LabelSize(390.0, 60.0))
        val placed = placeLabels(listOf(wide, label("b", 200, 140)), area.copy(bottom = 165.0))
        assertEquals(68.0, placed.getValue("a").box.y)
        assertFalse("b" in placed)
    }

    @Test fun keepsTheOtherLabelsWhenOneSectionFindsNoPlace() {
        val huge = LabelSize(900.0, 900.0)
        val marks = listOf(mark(1, 60, 60), mark(2, 200, 150).copy(full = huge), mark(3, 340, 60))
        val labels = layoutLabels(marks, area, emptyList(), 0) { g -> if (g.marks.any { it.n == 2 }) huge else small(g) }
        assertEquals(listOf(1, 3), labels.map { it.group.marks[0].n }.sorted())
    }

    @Test fun keepsLabelsAwayFromTheMapButtons() {
        val taken = LabelBox(350.0, 0.0, 50.0, 140.0)
        val b = placeLabels(listOf(label("a", 370, 100)), area.copy(taken = listOf(taken))).getValue("a").box
        assertTrue(b.x + b.width <= taken.x || b.y >= taken.y + taken.height)
    }

    @Test fun keepsTheChosenLabelClearOfTheButtonsWhenItIsPushedInside() {
        // Too wide to stand anywhere around its place without leaving the area
        val wide = label("a", 180, 150, pinned = true).copy(full = LabelSize(330.0, 100.0))
        val taken = listOf(LabelBox(350.0, 0.0, 50.0, 200.0), LabelBox(0.0, 200.0, 100.0, 100.0))
        val b = placeLabels(listOf(wide), area.copy(taken = taken)).getValue("a").box
        assertTrue(b.x >= 0 && b.x + b.width <= 350 && b.y >= 0 && b.y + b.height <= 200)
    }
}

class BridgesTest {
    private val samples = north()
    /** A gully 20 m deep between y = 100 and 130, on a gentle slope. */
    private val gully = HeightAt { _, y -> y * 0.1 - (if (y > 100 && y < 130) 20 else 0) }

    @Test fun carriesTheTrailStraightFromBankToBank() {
        val surface = overBridges(gully, listOf(bridgeSpan(samples, 11, 12)))
        for (y in listOf(90.0, 101.0, 115.0, 125.0, 129.0, 200.0)) assertNear(y * 0.1, surface.at(0.0, y), 0.005)
        // The ground beside the bridge is left alone
        assertNear(-8.5, surface.at(20.0, 115.0), 0.005)
    }

    @Test fun stillReachesABankThatIsNotLoaded() {
        val ground = HeightAt { _, y -> if (y > 120) Double.NaN else 40.0 - (if (y > 100) 20 else 0) }
        val surface = overBridges(ground, listOf(bridgeSpan(samples.map { it.copy(ele = 40.0) }, 11, 12)))
        for (y in listOf(101.0, 115.0, 129.0)) assertNear(40.0, surface.at(0.0, y), 0.005)
    }

    @Test fun givesATinyBridgeAVisibleLengthAlongTheTrail() =
        assertEquals(BridgeSpan(0.0, 50.0, Point(0.0, 1.0), 10.0, 0.0, 0.0), bridgeSpan(samples, 5, 5))
}

class AreasTest {
    private val fixture = fixtureTrek()
    private val trek = fixture.first
    private val sections = fixture.second.sections

    @Test fun limitsTheBoxOfAVeryLongSectionAroundItsWorstPoint() {
        val box = sectionArea(trek, sections[0].copy(start = 0, end = 300, peak = 290)).bounds
        assertEquals(1000.0, box.maxX - box.minX)
        assertTrue(box.maxX > trek.samples[290].x)
    }

    @Test fun savesEachAreaOnce() {
        // The overview, then each section with its distant landscape
        val areas = allAreas(trek, sections + sections[0].copy())
        assertEquals(5, areas.size)
        assertEquals(Area(Bounds(-1755.0, -625.0, 1755.0, 625.0), 3510.0 / 340), areas[0])
    }

    @Test fun usesTheLighterMeshOfPhones() {
        assertEquals(0.9, stretchArea(0.0, 0.0).cell)
        assertEquals(1000.0 / 500, sectionArea(trek, sections[0].copy(start = 0, end = 300)).cell)
    }

    @Test fun centresTheSharpMapCloseToTheWalkerAndNeverPastAGap() {
        for (i in trek.samples.indices) assertTrue(abs(closeMapCentre(trek.samples, i) - i) <= 5)
        val split = trek.samples.mapIndexed { i, s -> s.copy(segment = if (i < 98) 0 else 1) }
        assertEquals(97, closeMapCentre(split, 96))
        assertEquals(100, closeMapCentre(split, 98))
    }

    @Test fun listsEverySharpMapOfAWalk() {
        val block = sectionArea(trek, sections[0]).bounds
        val maps = closeMaps(trek, block)
        val inside = trek.samples.indices.filter { i -> trek.samples[i].let { it.x in block.minX..block.maxX && it.y in block.minY..block.maxY } }
        assertTrue(inside.all { closeMapBounds(trek.samples[closeMapCentre(trek.samples, it)]) in maps })
        assertEquals(maps.size, maps.toSet().size)
        assertTrue(closeMapHelps(MapLayer.IGN, block))
        assertFalse(closeMapHelps(MapLayer.PHOTO, stretchArea(0.0, 0.0).bounds))
    }

    @Test fun keepsTheWoodsAroundTheBlockWithinLimits() {
        assertEquals(1250.0, woodsArea(stretchArea(0.0, 0.0).bounds).longestSide, 1e-6)
        assertEquals(1400.0, woodsArea(Bounds(0.0, 0.0, 1000.0, 1000.0)).longestSide, 1e-6)
    }

    @Test fun respectsTheTileBudgetAndTheZoomLimit() {
        assertTrue(planTiles(Bounds(650000.0, 5660000.0, 660000.0, 5668000.0), 4096, 19, 40).count <= 40)
        assertEquals(19, planTiles(Bounds(0.0, 0.0, 10.0, 10.0), 4096, 19, 40).z)
    }
}

class ContoursTest {
    /** Looks north and down at 45 degrees, at a point 1000 m high. */
    private class Camera(distance: Double) : ContourCamera {
        override val width = 1000.0
        override val height = 700.0
        override val fov = 40.0
        override val position = Point3(0.0, -distance * 0.7, 1000 + distance * 0.7)
        private val focal = height / 2 / tan(fov * PI / 360)
        private val s = sqrt(0.5)

        override fun project(x: Double, y: Double, z: Double): ScreenPoint {
            val dy = y - position.y
            val dz = z - position.z
            val depth = (dy - dz) * s
            val px = width / 2 + x / depth * focal
            val py = height / 2 - (dy + dz) * s / depth * focal
            return ScreenPoint(px, py, depth > 1 && px > 0 && px < width && py > 0 && py < height)
        }
        override fun ray(px: Double, py: Double): Point3 {
            val right = (px - width / 2) / focal
            val up = (height / 2 - py) / focal
            return Point3(right, (1 + up) * s, (up - 1) * s)
        }
    }

    /** A plain slope rising to the north, 1 m every 2 m, seen from the south. */
    private val slope = HeightAt { _, y -> 1000 + y / 2 }
    private fun look(distance: Double, trail: List<Point> = emptyList(), ground: HeightAt = slope) =
        findContourSpots(Camera(distance), distance * 4, ground, trail)

    @Test fun writesTheAltitudeOfTheLineItStandsOn() {
        val spots = look(1500.0)
        assertTrue(spots.size > 3)
        for (s in spots) for (p in listOf(s.at, s.along)) assertNear(s.level.toDouble(), slope.at(p.x, p.y), 0.5)
    }

    @Test fun writesEvery50mFromAfarAndEvery10mUpClose() {
        assertTrue(look(3000.0).let { it.isNotEmpty() && it.all { s -> s.level % 50 == 0 } })
        val near = look(200.0)
        assertTrue(near.all { it.level % 10 == 0 } && near.any { it.level % 50 != 0 })
    }

    @Test fun writesNothingOnFlatOrUnknownGroundNorOverTheTrail() {
        assertEquals(emptyList(), look(1500.0) { _, _ -> 1003.0 })
        assertEquals(emptyList(), look(1500.0) { _, _ -> Double.NaN })
        assertEquals(emptyList(), look(1500.0, List(5000) { Point(it % 100 * 10.0, it / 100 * 14.0) }))
    }

    @Test fun seesMountainsInFront() {
        val eye = Point3(0.0, -1000.0, 1100.0)
        val target = Point3(0.0, 0.0, 1000.0)
        assertTrue(isClear(target, eye) { _, _ -> 900.0 })
        assertFalse(isClear(target, eye) { _, y -> if (abs(y + 500) < 50) 1200.0 else 900.0 })
    }
}
