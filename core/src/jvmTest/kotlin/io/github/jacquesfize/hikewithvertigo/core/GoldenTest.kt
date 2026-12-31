package io.github.jacquesfize.hikewithvertigo.core

import kotlinx.coroutines.test.runTest
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val EXACT = 1e-6
/** For values that went through 32-bit floats. */
private const val FLOAT = 1e-3

/** Same results as the web app on the recorded trail. */
class GoldenTest {
    private val want = Golden.analysis

    private fun assertSameTrack(expected: List<TrackSample>, actual: List<TrackSample>, heights: Boolean) {
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEachIndexed { i, (e, a) ->
            assertNear(e.x, a.x, EXACT, "x $i")
            assertNear(e.y, a.y, EXACT, "y $i")
            assertNear(e.lon, a.lon, 1e-10, "lon $i")
            assertNear(e.lat, a.lat, 1e-10, "lat $i")
            assertNear(e.dist, a.dist, EXACT, "dist $i")
            assertEquals(e.segment, a.segment)
            if (heights) assertNear(e.ele, a.ele, FLOAT, "ele $i")
        }
    }

    @Test fun acceptsTheFile() = assertEquals(Golden.gpx, checkGpx(Golden.gpx.name, Golden.gpx.segments.map(::cleanPoints)))

    @Test fun buildsTheSameTrack() {
        val origin = gpxOrigin(Golden.gpx)
        assertNear(want.origin.lon, origin.lon, 1e-12)
        assertNear(want.origin.lat, origin.lat, 1e-12)
        assertSameTrack(want.samples, buildTrack(Golden.gpx, origin), heights = false)
    }

    @Test fun asksOpenStreetMapTheSameQuestion() = assertEquals(Golden.osm.query, buildQuery(want.samples))

    @Test fun matchesTheSamePaths() = assertEquals(Golden.osm.facts, matchOsm(want.samples, Golden.osm.answer.elements, want.origin))

    @Test fun analysesTheWholeTrail() = runTest {
        // Not from the recorded samples: tan and ln differ in the last digit between JavaScript and the JVM
        val chunks = terrainChunks(buildTrack(Golden.gpx, gpxOrigin(Golden.gpx)))
        val recorded = terrainChunks(want.samples)
        assertEquals(recorded.map { it.start..it.end }, chunks.map { it.start..it.end })
        assertEquals(Golden.grids.size, chunks.size)
        // Grids may be asked for in any order
        val loader = GridLoader { bounds, _, cell ->
            assertEquals(Analysis.TERRAIN_CELL, cell)
            Golden.grids[chunks.indexOfFirst { it.bounds == bounds }]
        }
        val got = runAnalysis(Golden.gpx, loader, { Golden.osm.answer.elements })
        assertEquals(want.name, got.name)
        assertEquals(want.terrain, got.terrain)
        assertEquals(want.osmAvailable, got.osmAvailable)
        assertSameTrack(want.samples, got.samples, heights = true)
        want.metrics.zip(got.metrics).forEachIndexed { i, (e, a) ->
            assertNear(e.dropLeft, a.dropLeft, FLOAT, "dropLeft $i")
            assertNear(e.dropRight, a.dropRight, FLOAT, "dropRight $i")
            assertNear(e.slopeLeft, a.slopeLeft, FLOAT, "slopeLeft $i")
            assertNear(e.slopeRight, a.slopeRight, FLOAT, "slopeRight $i")
            assertNear(e.edgeLeft, a.edgeLeft, EXACT, "edgeLeft $i")
            assertNear(e.edgeRight, a.edgeRight, EXACT, "edgeRight $i")
            assertNear(e.gradient, a.gradient, FLOAT, "gradient $i")
            assertEquals(listOf(e.equipment, e.roadBridge, e.sac), listOf(a.equipment, a.roadBridge, a.sac))
        }
        assertNear(want.stats.length, got.stats.length, EXACT)
        assertNear(want.stats.ascent, got.stats.ascent, FLOAT)
        assertNear(want.stats.descent, got.stats.descent, FLOAT)
        assertNear(want.stats.minEle, got.stats.minEle, FLOAT)
        assertNear(want.stats.maxEle, got.stats.maxEle, FLOAT)
        for (side in listOf(Bounds::minX, Bounds::minY, Bounds::maxX, Bounds::maxY)) assertNear(side.get(want.bounds), side.get(got.bounds), EXACT)
        // From end to end: file, terrain, OpenStreetMap, score
        for (key in PresetKey.entries) assertSameScore(key, scoreTrek(got, presetSettings(key)))
    }

    private fun assertSameScore(key: PresetKey, got: ScoredTrek) {
        val expected = Golden.scored.getValue(key)
        assertEquals(expected.levels, got.levels.toList())
        expected.scores.forEachIndexed { i, s -> assertNear(s.toDouble(), got.scores[i].toDouble(), FLOAT, "$key score $i") }
        assertEquals(expected.sections.size, got.sections.size)
        for ((e, a) in expected.sections.zip(got.sections)) {
            assertEquals(listOf<Any>(e.id, e.start, e.end, e.level, e.peak, e.side), listOf<Any>(a.id, a.start, a.end, a.level, a.peak, a.side))
            assertNear(e.startDist, a.startDist, EXACT)
            assertNear(e.endDist, a.endDist, EXACT)
            assertNear(e.length, a.length, EXACT)
            assertNear(e.peakScore, a.peakScore, FLOAT)
            assertNear(e.maxDrop, a.maxDrop, FLOAT)
            assertEquals(e.reasons.map { Triple(it.factor, it.side, it.equipment) }, a.reasons.map { Triple(it.factor, it.side, it.equipment) })
            e.reasons.zip(a.reasons).forEach { (x, y) -> assertNear(x.value, y.value, FLOAT) }
        }
    }

    @Test fun scoresLikeTheWebApp() {
        assertEquals(PresetKey.entries.toSet(), Golden.scored.keys)
        for (key in PresetKey.entries) assertSameScore(key, scoreTrek(want, presetSettings(key)))
    }

    @Test fun findsTheKnownLengthOnTheExampleTrail() {
        val exposed = scoreTrek(want, presetSettings()).sections.sumOf { it.length }
        assertEquals(601, exposed.roundToInt())
        assertEquals(19, (100 * exposed / want.stats.length).roundToInt())
    }

    @Test fun explainsEachPointLikeTheWebApp() {
        for ((key, expected) in Golden.scored) {
            assertEquals(want.metrics.size, expected.points.size)
            expected.points.forEachIndexed { i, e ->
                val a = explainPoint(want.metrics[i], presetSettings(key))
                assertEquals(e.score, a.score)
                assertEquals(
                    e.factors.map { listOf(it.factor, it.side, it.points, it.weight, it.ramp?.from, it.ramp?.to) },
                    a.factors.map { listOf(it.factor, it.side, it.points, it.weight, it.ramp?.from, it.ramp?.to) },
                )
                e.factors.zip(a.factors).forEach { (x, y) ->
                    assertNear(x.value, y.value, EXACT)
                    assertNear(x.full, y.full, EXACT)
                    assertNear(x.effect, y.effect, EXACT)
                }
            }
        }
    }

    @Test fun repairsHeightsLikeTheWebApp() {
        val t = Golden.terrain
        val ign = t.ign.toFloatArray()
        fun same(name: String, expected: List<Float>, actual: FloatArray) {
            assertEquals(expected.size, actual.size)
            expected.forEachIndexed { i, v -> assertNear(v.toDouble(), actual[i].toDouble(), FLOAT, "$name $i") }
        }
        assertTrue(ign.any { it.isNaN() })
        same("patched", t.patched, patchHeights(ign, t.world.toFloatArray(), t.width, t.height))
        same("trimmed", t.trimmed, trimBorder(ign, t.width, t.height))
        same("shrunk", t.shrunk, shrink(ign, t.width / 2, t.height / 2, 2))
        for (s in t.unstepped) same("unstepped ${s.cell}", s.data, removeSteps(ign, t.width, t.height, s.cell))
        for (c in t.lattice) assertEquals(c.cell, latticeCell(c.wanted))
    }

    /** Not in the web app: a walk along the real trail, both ways, with ordinary GPS errors. */
    @Test fun announcesEachSectionOfTheTrail() {
        val sections = Golden.scored.getValue(PresetKey.SENSITIVE).sections
        for (seed in 1..20) for (backwards in listOf(false, true)) {
            val random = java.util.Random(seed.toLong())
            val follower = HikeFollower(HikePlan(want.name, want.origin, want.samples, sections), start = 0)
            val events = mutableListOf<HikeEvent>()
            var ex = 0.0
            var ey = 0.0
            for ((i, s) in (if (backwards) want.samples.reversed() else want.samples).withIndex()) {
                ex = ex * 0.8 + random.nextGaussian() * 4
                ey = ey * 0.8 + random.nextGaussian() * 4
                val p = toLonLat(s.x + ex, s.y + ey, want.origin)
                // 10 m in 5 s: a fast walk
                val now = i * Following.INTERVAL
                events += follower.onFix(Fix(p.lon, p.lat, 8.0, now), now)
            }
            val told = events.flatMap { e ->
                when (e) {
                    is HikeEvent.Ahead -> e.sections.map { it.id }
                    is HikeEvent.Inside -> listOf(e.section.id)
                    else -> error("$e")
                }
            }
            assertEquals(sections.map { it.id }.toSet(), told.toSet(), "seed $seed, backwards $backwards")
            assertEquals(sections.size, told.size, "seed $seed, backwards $backwards: $told")
        }
    }
}
