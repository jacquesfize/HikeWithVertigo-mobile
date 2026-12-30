package io.github.jacquesfize.hikewithvertigo.data

import io.github.jacquesfize.hikewithvertigo.core.OsmPoint
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OverpassClientTest {
    private fun query(answer: (Asked) -> MockResponse) = FakeWeb(answer).use { web ->
        runBlocking { OverpassClient(web.http()).query("[out:json];way(1);out;") } to web
    }

    @Test fun readsElements() {
        val (elements, web) = query {
            text(
                """{"version":0.6,"osm3s":{},"elements":[
                {"type":"way","id":12345678901,"bounds":{"minlat":1},"nodes":[1,2],"geometry":[{"lat":45.1,"lon":5.2},null],"tags":{"highway":"path"}},
                {"type":"node","id":2,"lat":45,"lon":5}]}""",
            )
        }
        assertEquals(12345678901, elements!![0].id)
        assertEquals(listOf(OsmPoint(45.1, 5.2), null), elements[0].geometry)
        assertEquals("path", elements[0].tags["highway"])
        assertEquals(45.0, elements[1].lat)
        val asked = web.asked.single()
        assertEquals("POST", asked.request.method)
        assertEquals("overpass-api.de", asked.url.host)
        assertEquals("data=%5Bout%3Ajson%5D%3Bway%281%29%3Bout%3B", asked.request.body!!.utf8())
    }

    @Test fun asksTheSecondServer() {
        val (elements, web) = query { if (it.url.host == "overpass-api.de") status(504) else text("""{"elements":[]}""") }
        assertEquals(emptyList(), elements)
        assertEquals(listOf("overpass-api.de", "overpass.private.coffee"), web.asked.map { it.url.host })
    }

    @Test fun givesUpQuietly() {
        for (bad in listOf(
            status(504), text("<html>busy</html>"), text("{}"),
            text("""{"elements":[],"remark":"runtime Error: Query timed out"}"""),
        )) {
            val (elements, web) = query { bad }
            assertNull(elements)
            assertEquals(2, web.asked.size)
        }
    }
}
