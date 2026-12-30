package io.github.jacquesfize.hikewithvertigo.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OsmTest {
    private var id = 0L
    private fun place(x: Double, y: Double) = toLonLat(x, y, ORIGIN).let { OsmPoint(it.lat, it.lon) }
    private fun way(x1: Int, y1: Int, x2: Int, y2: Int, vararg tags: Pair<String, String>) =
        OsmElement("way", ++id, tags.toMap(), geometry = listOf(place(x1.toDouble(), y1.toDouble()), null, place(x2.toDouble(), y2.toDouble())))
    private fun node(x: Int, y: Int, vararg tags: Pair<String, String>) =
        place(x.toDouble(), y.toDouble()).let { OsmElement("node", ++id, tags.toMap(), it.lat, it.lon) }
    private fun match(vararg elements: OsmElement) = matchOsm(north(), elements.toList(), ORIGIN)

    @Test fun takesTheNearestWayGoingTheSameDirection() {
        val facts = match(
            way(3, -10, 3, 500, "highway" to "path", "sac_scale" to "mountain_hiking"),
            way(11, -10, 11, 500, "highway" to "path", "sac_scale" to "difficult_alpine_hiking", "safety_rope" to "yes"),
            way(-50, 200, 50, 200, "highway" to "via_ferrata"),
        )
        assertTrue(facts.all { it.sac == 2 && it.equipment.isEmpty() })
    }

    @Test fun ignoresWaysTooFarAwayAndRoadBridges() {
        val facts = match(
            way(25, -10, 25, 500, "highway" to "path", "ladder" to "yes"),
            way(0, -10, 0, 500, "highway" to "residential", "bridge" to "yes"),
        )
        assertTrue(facts.all { it.equipment.isEmpty() && it.sac == null })
    }

    @Test fun keepsRoadBridgesApartEvenVeryShortOnes() {
        val facts = match(
            way(0, -10, 0, 103, "highway" to "track"),
            way(0, 103, 0, 106, "highway" to "track", "bridge" to "yes"),
            way(0, 106, 0, 300, "highway" to "track"),
            way(0, 300, 0, 500, "highway" to "residential", "bridge" to "yes"),
        )
        assertEquals(10, facts.indexOfFirst { it.roadBridge })
        assertTrue(facts.count { it.roadBridge } > 15)
        assertTrue(facts.all { it.equipment.isEmpty() })
    }

    @Test fun keepsShortLaddersAndNodesThatBelongToTheTrail() {
        val facts = match(
            way(0, -10, 0, 203, "highway" to "path"),
            way(0, 203, 0, 206, "highway" to "ladder"),
            way(0, 206, 0, 500, "highway" to "path"),
            way(12, 300, 12, 303, "highway" to "ladder"),
            node(0, 203, "safety_rope" to "yes"),
            node(10, 100, "ladder" to "yes"),
        )
        val found = facts.withIndex().filter { it.value.equipment.isNotEmpty() }
        assertEquals(20, found.single().index)
        assertEquals(listOf(Equipment.LADDER, Equipment.CABLE), found.single().value.equipment)
    }

    @Test fun readsEveryKindOfEquipmentAndTunnels() {
        fun on(vararg tags: Pair<String, String>) = match(way(0, -10, 0, 500, *tags))[20]
        assertEquals(listOf(Equipment.VIA_FERRATA), on("highway" to "via_ferrata").equipment)
        assertEquals(listOf(Equipment.VIA_FERRATA), on("highway" to "path", "via_ferrata_scale" to "2").equipment)
        assertEquals(listOf(Equipment.LADDER, Equipment.CABLE), on("highway" to "path", "rungs" to "yes", "safety_rope" to "yes").equipment)
        assertEquals(listOf(Equipment.ASSISTED), on("highway" to "path", "assisted_trail" to "yes", "ladder" to "no").equipment)
        assertEquals(listOf(Equipment.BRIDGE), on("highway" to "path", "bridge" to "yes").equipment)
        assertEquals(emptyList(), on("highway" to "path", "bridge" to "boardwalk").equipment)
        assertTrue(on("highway" to "path", "tunnel" to "yes").tunnel)
        assertFalse(on("highway" to "path", "tunnel" to "culvert").tunnel)
    }

    @Test fun asksForCoarseSquaresAndNeverSendsTheRoute() {
        val samples = north(400)
        val query = buildQuery(samples)
        val boxes = Regex("way\\(([^)]*)\\)").findAll(query).map { m -> m.groupValues[1].split(",").map { it.toDouble() } }.toList()
        // Only two decimals: about 1 km, far too coarse to describe a path
        assertFalse(Regex("\\d\\.\\d{3}").containsMatchIn(query))
        assertFalse("around" in query)
        assertTrue(samples.all { s -> boxes.any { (a, b, c, d) -> s.lat in a..c && s.lon in b..d } })
        assertTrue(boxes.size < 5)
    }

    @Test fun writesSquaresAroundTheOriginOfTheWorld() {
        val query = buildQuery(listOf(TrackSample(0.0, 0.0, lon = -0.03, lat = 0.01, ele = 0.0, dist = 0.0, segment = 0)))
        assertTrue("way(0.00,-0.04,0.02,-0.02)" in query, query)
    }
}
