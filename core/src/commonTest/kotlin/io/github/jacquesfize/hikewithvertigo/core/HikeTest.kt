package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val STEP = Following.INTERVAL

/** Follows invented walks. GPS errors drift slowly, as real ones do. */
private class Walk(
    val samples: List<TrackSample>, vararg sections: Section, lead: Double = Following.ALERT_DISTANCE, val noise: Double = 0.0, seed: Int = 1,
) {
    val follower = HikeFollower(HikePlan(null, ORIGIN, samples, sections.toList()), lead, start = 0)
    private val random = Random(seed)
    private var ex = 0.0
    private var ey = 0.0
    var now = 0L
    val events = mutableListOf<HikeEvent>()
    /** Place found after each position. */
    val places = mutableListOf<TrailPlace?>()
    val status get() = follower.status

    private fun bell() = List(12) { random.nextDouble() }.sum() - 6
    fun at(p: Point, accuracy: Double = max(noise, 5.0)): List<HikeEvent> {
        now += STEP
        ex = ex * 0.8 + bell() * noise * 0.6 / sqrt(2.0)
        ey = ey * 0.8 + bell() * noise * 0.6 / sqrt(2.0)
        val place = toLonLat(p.x + ex, p.y + ey, ORIGIN)
        return follower.onFix(Fix(place.lon, place.lat, accuracy, now), now).also { events += it; places += status.place }
    }
    fun on(dist: Double): Point {
        val i = samples.indexOfFirst { it.dist >= dist }.coerceAtLeast(1)
        val a = samples[i - 1]
        val b = samples[i]
        val t = if (b.dist > a.dist) (dist - a.dist) / (b.dist - a.dist) else 0.0
        return Point(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
    }
    /** Along the trail, at 1.2 m/s. */
    fun walk(from: Double, to: Double, check: (Double) -> Unit = {}) {
        val pace = if (to > from) 6.0 else -6.0
        var d = from
        while ((to - d) * pace >= 0) {
            at(on(d))
            check(d)
            d += pace
        }
    }
    fun silence(ms: Long) {
        val end = now + ms
        while (now < end) { now += STEP; events += follower.tick(now) }
    }
    val ahead get() = events.filterIsInstance<HikeEvent.Ahead>()
}

private fun section(from: Double, to: Double, level: Int = 2) = Section(
    "${from.toInt()}-${to.toInt()}", (from / 10).toInt(), (to / 10).toInt(), from, to, to - from, level, 60.0, (from / 10).toInt(), 20.0, Side.LEFT, emptyList(),
)
private fun line(vararg corners: Pair<Double, Double>): List<TrackSample> {
    val points = mutableListOf<Point>()
    for (i in 0 until corners.size - 1) {
        val (ax, ay) = corners[i]
        val (bx, by) = corners[i + 1]
        val n = max(1, (hypot(bx - ax, by - ay) / 10).toInt())
        for (k in 0 until n) points += Point(ax + (bx - ax) * k / n, ay + (by - ay) * k / n)
    }
    return track(points + corners.last().let { Point(it.first, it.second) })
}
private fun circle(radius: Double) = (2 * PI * radius / 10).toInt().let { n -> track(List(n + 1) { Point(radius * sin(2 * PI * it / n), radius * cos(2 * PI * it / n)) }) }
/** Up and down exactly the same path, 1 km each way. */
private val RETURN = line(0.0 to 0.0, 0.0 to 1000.0, 0.0 to 0.0)
private val STRAIGHT = line(0.0 to 0.0, 0.0 to 2000.0)
private const val SEEDS = 60

class HikeTest {
    // Place on the trail

    @Test fun followsALineInBothDirections() {
        for (seed in 1..SEEDS) {
            val go = Walk(STRAIGHT, noise = 8.0, seed = seed)
            go.walk(0.0, 1500.0) { if (it > 60) assertNear(it, go.status.place!!.dist, 45.0, "seed $seed") }
            assertEquals(1, go.status.place!!.direction)
            val back = Walk(STRAIGHT, noise = 8.0, seed = seed)
            back.walk(1500.0, 200.0) { if (it < 1440) assertNear(it, back.status.place!!.dist, 45.0, "seed $seed") }
            assertEquals(-1, back.status.place!!.direction)
        }
    }

    @Test fun keepsTheRightPassOnAReturnTrip() {
        for (seed in 1..SEEDS) {
            val walk = Walk(RETURN, noise = 8.0, seed = seed)
            // At the far end both passes are the same for a while: only what follows tells going on from turning back
            walk.walk(0.0, 1990.0) { if (it !in 950.0..1150.0) assertNear(it, walk.status.place!!.dist, 60.0, "seed $seed") }
        }
    }

    @Test fun turningBackEarlyDoesNotJumpToTheOtherPass() {
        for (seed in 1..SEEDS) {
            val walk = Walk(RETURN, noise = 6.0, seed = seed)
            walk.walk(0.0, 600.0)
            walk.walk(600.0, 100.0) { assertNear(it, walk.status.place!!.dist, 60.0, "seed $seed") }
            assertEquals(-1, walk.status.place!!.direction)
        }
    }

    @Test fun startsALoopAtItsBeginningAndNotItsEnd() {
        val loop = circle(300.0)
        val length = loop.last().dist
        for (seed in 1..SEEDS) {
            val walk = Walk(loop, noise = 6.0, seed = seed)
            walk.walk(0.0, length - 1) { if (it > 60) assertNear(it, walk.status.place!!.dist, 45.0, "seed $seed") }
            // The other way round is just as good
            val back = Walk(loop, noise = 6.0, seed = seed)
            back.walk(length, 100.0) { if (it < length - 100) assertNear(it, back.status.place!!.dist, 45.0, "back, seed $seed") }
        }
    }

    @Test fun staysOnItsPassWhereTheTrailCrossesItself() {
        val eight = line(0.0 to -500.0, 0.0 to 500.0, 400.0 to 500.0, 400.0 to 0.0, -400.0 to 0.0)
        for (seed in 1..SEEDS) {
            val walk = Walk(eight, noise = 8.0, seed = seed)
            walk.walk(0.0, eight.last().dist - 5) { assertNear(it, walk.status.place!!.dist, 60.0, "seed $seed") }
        }
    }

    @Test fun tellsBendsApart() {
        // Ten legs of 100 m, 20 m from each other
        val corners = (0..10).flatMap { i -> if (i % 2 == 0) listOf(0.0 to i * 20.0, 100.0 to i * 20.0) else listOf(100.0 to i * 20.0, 0.0 to i * 20.0) }
        val bends = line(*corners.toTypedArray())
        var wrong = 0
        var all = 0
        for (seed in 1..SEEDS) {
            val walk = Walk(bends, noise = 8.0, seed = seed)
            walk.walk(0.0, bends.last().dist - 1) { all++; if (abs(it - walk.status.place!!.dist) > 60) wrong++ }
        }
        assertTrue(wrong < all * 0.05, "$wrong of $all")
    }

    @Test fun catchesUpAfterAShortcut() {
        val bend = line(0.0 to 0.0, 300.0 to 0.0, 300.0 to 60.0, 0.0 to 60.0)
        val walk = Walk(bend)
        walk.walk(0.0, 150.0)
        for (y in 6..60 step 6) walk.at(Point(150.0, y.toDouble()))
        walk.walk(516.0, 620.0)
        assertNear(620.0, walk.status.place!!.dist, 15.0)
        assertEquals(1, walk.status.place!!.direction)
    }

    @Test fun crossesTheGapBetweenTwoSegments() {
        val first = track(List(31) { Point(0.0, it * 10.0) })
        val second = track(List(31) { Point(0.0, 500 + it * 10.0) }, segment = 1, from = 300.0)
        val walk = Walk(first + second, section(420.0, 480.0))
        for (y in 0..290 step 6) walk.at(Point(0.0, y.toDouble()))
        // Nothing is known between the two: that is off the trail
        for (y in 296..494 step 6) walk.at(Point(0.0, y.toDouble()))
        assertEquals(listOf(HikeEvent.OffTrail::class, HikeEvent.BackOnTrail::class), walk.events.map { it::class })
        for (y in 500..700 step 6) walk.at(Point(0.0, y.toDouble()))
        assertNear(500.0, walk.status.place!!.dist, 10.0)
        assertEquals(1, walk.ahead.size)
    }

    @Test fun ignoresAPositionNoOneCouldReach() {
        val walk = Walk(STRAIGHT, section(1000.0, 1100.0))
        walk.walk(0.0, 300.0)
        walk.at(Point(0.0, 950.0))
        assertNear(300.0, walk.status.place!!.dist, 10.0)
        walk.walk(306.0, 400.0)
        assertTrue(walk.events.isEmpty())
    }

    @Test fun believesAFarPositionThatLasts() {
        val walk = Walk(STRAIGHT)
        walk.walk(0.0, 100.0)
        walk.walk(900.0, 960.0)
        assertNear(960.0, walk.status.place!!.dist, 10.0)
    }

    // Alerts

    @Test fun announcesEachSectionOnceAtTheChosenDistance() {
        for (lead in Following.ALERT_DISTANCES) for (seed in 1..SEEDS) {
            val walk = Walk(STRAIGHT, section(500.0, 600.0), section(1200.0, 1300.0, 4), lead = lead, noise = 6.0, seed = seed)
            walk.walk(0.0, 1500.0)
            assertEquals(listOf("500-600", "1200-1300"), walk.ahead.map { it.sections.single().id }, "lead $lead, seed $seed")
            assertEquals(2, walk.events.size)
            for (a in walk.ahead) assertTrue(a.gap in lead - 35..lead, "${a.gap}")
        }
    }

    @Test fun announcesBackwardsFromTheOtherEnd() {
        val walk = Walk(STRAIGHT, section(500.0, 600.0), section(1200.0, 1300.0))
        walk.walk(1600.0, 100.0)
        assertEquals(listOf("1200-1300", "500-600"), walk.ahead.map { it.sections.single().id })
        assertTrue(walk.ahead.all { it.direction == -1 && it.gap in 90.0..100.0 })
    }

    @Test fun staysQuietWhileWaitingAtTheLimit() {
        for (seed in 1..SEEDS) {
            val walk = Walk(STRAIGHT, section(500.0, 600.0), noise = 10.0, seed = seed)
            walk.walk(200.0, 400.0)
            repeat(200) { walk.at(walk.on(400.0)) }
            walk.walk(400.0, 700.0)
            assertEquals(1, walk.events.size, "seed $seed: ${walk.events}")
        }
    }

    @Test fun announcesAgainOnAnotherApproach() {
        val walk = Walk(STRAIGHT, section(500.0, 600.0))
        walk.walk(300.0, 450.0)
        walk.walk(450.0, 380.0)
        walk.walk(380.0, 450.0)
        assertEquals(1, walk.ahead.size, "hesitating nearby")
        walk.walk(450.0, 300.0)
        walk.walk(300.0, 450.0)
        assertEquals(2, walk.ahead.size, "after going away")
        walk.walk(450.0, 660.0)
        assertEquals(2, walk.ahead.size)
        walk.walk(660.0, 300.0)
        assertEquals(3, walk.ahead.size, "back through it from the other end")
        assertEquals(-1, walk.ahead.last().direction)
    }

    @Test fun tellsWhenStartingInsideASection() {
        val walk = Walk(STRAIGHT, section(500.0, 600.0), section(1200.0, 1300.0))
        walk.walk(550.0, 900.0)
        val inside = assertIs<HikeEvent.Inside>(walk.events.single())
        assertNear(50.0, inside.left, 5.0)
        assertNull(walk.status.inside)
        walk.walk(900.0, 1250.0)
        assertEquals("1200-1300", walk.status.inside?.id)
        assertEquals(1, walk.ahead.size)
        assertEquals(2, walk.events.size)
    }

    @Test fun announcesTogetherSectionsThatComeTogether() {
        val walk = Walk(STRAIGHT, section(60.0, 90.0, 1), section(95.0, 120.0, 3), section(200.0, 300.0))
        walk.walk(0.0, 400.0)
        assertEquals(listOf(listOf("60-90", "95-120"), listOf("200-300")), walk.ahead.map { a -> a.sections.map { it.id } })
        assertEquals(3, walk.ahead.first().sections.hardest())
        assertEquals(2, walk.events.size)
    }

    @Test fun announcesOnBothWaysOfAReturnTrip() {
        for (seed in 1..SEEDS) {
            val walk = Walk(RETURN, section(400.0, 500.0), section(1500.0, 1600.0), noise = 6.0, seed = seed)
            walk.walk(0.0, 1900.0)
            assertEquals(listOf("400-500", "1500-1600"), walk.ahead.map { it.sections.single().id }, "seed $seed")
            assertEquals(2, walk.events.size)
        }
    }

    @Test fun saysWhatIsNext() {
        val walk = Walk(STRAIGHT, section(500.0, 600.0), section(1200.0, 1300.0))
        walk.walk(0.0, 120.0)
        assertEquals("500-600", walk.status.next?.id)
        assertNear(380.0, walk.status.gap, 10.0)
        walk.walk(120.0, 1350.0)
        assertNull(walk.status.next)
    }

    @Test fun keepsWhatWasSaidWhenTheSettingsChange() {
        val walk = Walk(STRAIGHT, section(500.0, 600.0))
        walk.walk(300.0, 450.0)
        walk.follower.setSections(listOf(section(490.0, 640.0, 3), section(700.0, 720.0)))
        walk.walk(450.0, 560.0)
        assertEquals(1, walk.events.size)
        assertEquals("490-640", walk.status.inside?.id)
        walk.walk(560.0, 650.0)
        assertEquals("700-720", walk.ahead.last().sections.single().id)
        walk.follower.setSections(emptyList())
        assertNull(walk.status.next)
    }

    // Signal

    @Test fun tellsOnceWhenTheSignalIsLostAndBack() {
        val walk = Walk(STRAIGHT, section(500.0, 600.0))
        walk.walk(0.0, 200.0)
        walk.silence(40_000)
        assertTrue(walk.events.isEmpty())
        assertEquals(false, walk.status.here?.fresh)
        walk.silence(300_000)
        assertEquals(listOf<HikeEvent>(HikeEvent.SignalBad(Signal.LOST)), walk.events)
        walk.walk(450.0, 456.0)
        assertEquals(Signal.LOST, walk.status.signal)
        walk.walk(462.0, 480.0)
        assertEquals(Signal.GOOD, walk.status.signal)
        // The alert does not wait until the signal is trusted again
        assertEquals(listOf(HikeEvent.SignalBad::class, HikeEvent.Ahead::class, HikeEvent.SignalBack::class), walk.events.map { it::class })
    }

    @Test fun imprecisePositionsAreShownButNeverTrusted() {
        val walk = Walk(STRAIGHT, section(300.0, 400.0))
        walk.walk(0.0, 60.0)
        repeat(20) { walk.at(walk.on(350.0), accuracy = 90.0) }
        assertEquals(listOf<HikeEvent>(HikeEvent.SignalBad(Signal.IMPRECISE)), walk.events)
        assertEquals(90.0, walk.status.here?.accuracy)
        assertNear(60.0, walk.status.place!!.dist, 10.0)
        walk.silence(60_000)
        assertEquals(Signal.LOST, walk.status.signal)
        assertEquals(1, walk.events.size)
        assertTrue(walk.follower.onFix(Fix(5.85, 45.3, Double.NaN, walk.now + 1), walk.now + 1).isEmpty())
    }

    @Test fun waitsLongerForTheFirstPosition() {
        val walk = Walk(STRAIGHT)
        walk.silence(115_000)
        assertTrue(walk.events.isEmpty())
        assertEquals(Signal.SEARCHING, walk.status.signal)
        walk.silence(20_000)
        assertEquals(listOf<HikeEvent>(HikeEvent.SignalBad(Signal.LOST)), walk.events)
    }

    @Test fun ignoresAnOldPosition() {
        val walk = Walk(STRAIGHT, section(500.0, 600.0))
        val place = toLonLat(0.0, 450.0, ORIGIN)
        walk.follower.onFix(Fix(place.lon, place.lat, 5.0, -60_000), 0)
        assertNull(walk.status.here)
        assertEquals(Signal.SEARCHING, walk.status.signal)
    }

    @Test fun knowsAtOnceWhenLocationIsSwitchedOff() {
        val walk = Walk(STRAIGHT)
        walk.walk(0.0, 60.0)
        assertEquals(listOf<HikeEvent>(HikeEvent.SignalBad(Signal.LOST)), walk.follower.onSwitchedOff())
        assertTrue(walk.follower.onSwitchedOff().isEmpty())
    }

    // Off the trail

    @Test fun tellsWhenLeavingTheTrailAndComingBack() {
        val walk = Walk(STRAIGHT, section(500.0, 600.0))
        walk.walk(0.0, 300.0)
        for (x in 0..200 step 6) walk.at(Point(x.toDouble(), 300.0))
        assertIs<HikeEvent.OffTrail>(walk.events.single())
        assertNull(walk.status.place)
        assertNear(198.0, walk.status.away!!, 10.0)
        for (y in 300..450 step 6) walk.at(Point(200.0, y.toDouble()))
        assertEquals(1, walk.events.size, "no alert from a place that is not on the trail")
        for (x in 200 downTo 0 step 6) walk.at(Point(x.toDouble(), 450.0))
        assertEquals(listOf(HikeEvent.OffTrail::class, HikeEvent.BackOnTrail::class, HikeEvent.Ahead::class), walk.events.map { it::class })
        assertNull(walk.status.away)
    }

    @Test fun reachingTheTrailFromTheCarParkIsNoAlert() {
        val walk = Walk(STRAIGHT)
        for (x in 400 downTo 0 step 6) walk.at(Point(x.toDouble(), 0.0)).also { if (x == 202) assertNotNull(walk.status.away) }
        walk.walk(0.0, 100.0)
        assertTrue(walk.events.isEmpty())
        assertNotNull(walk.status.place)
    }

    @Test fun poorSignalOnTheTrailIsNotLeavingIt() {
        for (seed in 1..SEEDS) {
            val walk = Walk(STRAIGHT, noise = 20.0, seed = seed)
            walk.walk(0.0, 1900.0)
            assertTrue(walk.events.isEmpty(), "seed $seed: ${walk.events}")
        }
    }
}
