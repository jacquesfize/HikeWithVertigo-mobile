package io.github.jacquesfize.hikewithvertigo.core

import org.w3c.dom.Document
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Ported from web/src/exports/gpx.test.ts. */
class GpxExportTest {
    private val text = object : WaypointText {
        override fun name(section: Section, index: Int) = "${index + 1}. A & B"
        override fun description(section: Section) = "vide <45 m> \"à droite\""
    }

    private fun build(name: String = "L'Œille & <co>", change: (TrackSample, Int) -> TrackSample = { s, _ -> s }): String {
        val (trek, scored) = fixtureTrek()
        return buildGpx(trek.copy(samples = trek.samples.mapIndexed { i, s -> change(s, i) }), scored.sections, name, text)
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

    @Test fun keepsEverySampleAndSeparatesSegments() {
        val gpx = parse(build { s, i -> if (i >= 200) s.copy(segment = 1) else s })
        assertEquals(301, gpx.all("trkpt").size)
        assertEquals(listOf(200, 101), gpx.all("trkseg").map { it.getElementsByTagName("trkpt").length })
    }

    @Test fun omitsUnknownHeights() = assertFalse("NaN" in build { s, i -> if (i == 0) s.copy(ele = Double.NaN) else s })

    @Test fun writesPlainNumbers() {
        val xml = build { s, i -> if (i == 0) s.copy(lat = -0.00001, lon = -73.5, ele = -3.04) else s }
        assertContains(xml, "<trkpt lat=\"-0.000010\" lon=\"-73.500000\"><ele>-3.0</ele></trkpt>")
    }
}
