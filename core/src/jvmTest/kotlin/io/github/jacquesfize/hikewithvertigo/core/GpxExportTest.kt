package io.github.jacquesfize.hikewithvertigo.core

import org.w3c.dom.Document
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Ported from web/src/exports/gpx.test.ts, except for the track: see [buildGpx]. */
class GpxExportTest {
    private val text = object : WaypointText {
        override fun name(section: Section, index: Int) = "${index + 1}. A & B"
        override fun description(section: Section) = "vide <45 m> \"à droite\""
    }

    private val points = listOf(listOf(GpxPoint(5.8, 45.3, 1200.0), GpxPoint(5.81, 45.31)), listOf(GpxPoint(-73.5, -0.00001, -3.04), GpxPoint(-73.51, 0.0)))
    private fun build(name: String = "L'Œille & <co>", segments: List<List<GpxPoint>> = points): String {
        val (trek, scored) = fixtureTrek()
        return buildGpx(trek, ParsedGpx(null, segments), scored.sections, name, text)
    }
    private fun parse(xml: String): Document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())
    private fun Document.all(tag: String) = getElementsByTagName(tag).let { list -> List(list.length) { list.item(it) as Element } }

    @Test fun escapesNamesAndDescriptions() {
        val xml = build()
        assertContains(xml, "<name>L&apos;Œille &amp; &lt;co&gt;</name>")
        assertContains(xml, "<desc>vide &lt;45 m&gt; &quot;à droite&quot;</desc>")
        assertEquals("abc\n", escapeXml("a\u0000b\u000bc\n"))
    }

    @Test fun staysReadableWhateverTheName() {
        val name = "]]> <!-- \u0001\uFFFF & 🏔 &amp; </name>"
        assertEquals("]]> <!--  & 🏔 &amp; </name>", parse(build(name)).all("name").first().textContent)
    }

    @Test fun writesOneWaypointPerSectionAtItsStart() {
        val points = parse(build()).all("wpt")
        assertEquals(2, points.size)
        val start = fixtureTrek().first.samples[120]
        assertEquals(start.lat, points[0].getAttribute("lat").toDouble(), 1e-6)
        assertEquals(start.lon, points[0].getAttribute("lon").toDouble(), 1e-6)
    }

    @Test fun followsTheOrderOfElementsOfGpx11() {
        val xml = build()
        assertTrue(xml.indexOf("<metadata>") < xml.indexOf("<wpt"))
        assertTrue(xml.lastIndexOf("</wpt>") < xml.indexOf("<trk>"))
        val waypoint = "<wpt [^>]+><ele>[^<]+</ele><name>[^<]+</name><desc>[^<]+</desc><sym>[^<]+</sym><type>[^<]+</type></wpt>"
        assertTrue(Regex(waypoint).containsMatchIn(xml))
    }

    private fun reopen(xml: String) = ParsedGpx(Golden.gpx.name, parse(xml).all("trkseg").map { segment ->
        val list = segment.getElementsByTagName("trkpt")
        List(list.length) { i ->
            val p = list.item(i) as Element
            GpxPoint(p.getAttribute("lon").toDouble(), p.getAttribute("lat").toDouble(), p.getElementsByTagName("ele").item(0)?.textContent?.toDouble())
        }
    })

    /** The same points give the same analysis: 601 m exposed again, and not 440. */
    @Test fun givesTheSameTrailWhenOpenedAgain() {
        assertEquals(points, reopen(build()).segments)
        assertEquals(Golden.gpx, reopen(build(segments = Golden.gpx.segments)))
    }

    @Test fun omitsUnknownHeights() = assertFalse("NaN" in build(segments = listOf(listOf(GpxPoint(1.0, 2.0, Double.NaN), GpxPoint(1.1, 2.0)))))

    @Test fun writesPlainNumbers() = assertContains(build(), "<trkpt lat=\"-0.00001\" lon=\"-73.5\"><ele>-3.04</ele></trkpt>")
}
