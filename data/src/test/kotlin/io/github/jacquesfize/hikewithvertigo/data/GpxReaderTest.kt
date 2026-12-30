package io.github.jacquesfize.hikewithvertigo.data

import io.github.jacquesfize.hikewithvertigo.core.GpxErrorCode
import io.github.jacquesfize.hikewithvertigo.core.GpxException
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream
import java.nio.charset.Charset
import java.util.Collections
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun parse(xml: String, charset: Charset = Charsets.UTF_8) = GpxReader.parse(xml.toByteArray(charset).inputStream())
private fun code(xml: String) = try { parse(xml); null } catch (e: GpxException) { e.code }
private fun pts(n: Int, tag: String = "trkpt", lat0: Double = 45.0) =
    (0 until n).joinToString("") { """<$tag lat="${lat0 + it * 0.001}" lon="5.5"></$tag>""" }
private fun gpx(body: String) = """<?xml version="1.0"?><gpx xmlns="http://www.topografix.com/GPX/1/1">$body</gpx>"""
private fun seg(vararg points: Pair<Double, Double>) =
    points.joinToString("", "<trkseg>", "</trkseg>") { (lat, lon) -> """<trkpt lat="$lat" lon="$lon"/>""" }

@RunWith(RobolectricTestRunner::class)
class GpxReaderTest {
    @Test fun readsTracksNamesAndMissingHeights() {
        val r = parse(gpx("<trk><name>A &amp; B</name><trkseg>${pts(5)}</trkseg></trk>"))
        assertEquals("A & B", r.name)
        assertEquals(1, r.segments.size)
        assertTrue(r.segments[0].all { it.ele == null })
    }

    @Test fun acceptsPrefixesAndTextBeforeTheDeclaration() {
        for (declared in listOf("""xmlns:g="http://www.topografix.com/GPX/1/1"""", "")) {
            val xml = "\uFEFF\n<?xml version=\"1.0\"?><g:gpx $declared><g:trk><g:trkseg>${pts(5, "g:trkpt")}</g:trkseg></g:trk></g:gpx>"
            assertEquals(5, parse(xml).segments[0].size)
        }
    }

    @Test fun usesRoutesWhenThereIsNoTrack() {
        val r = parse(gpx("<trk><name>Empty</name></trk><rte><name>R</name>${pts(5, "rtept")}</rte>"))
        assertEquals("R" to listOf(5), r.name to r.segments.map { it.size })
    }

    @Test fun dropsInvalidAndDuplicatePoints() {
        val bad = """<trkpt lat="x" lon="5"/><trkpt lat="" lon=""/><trkpt lat="95" lon="5"/><trkpt lon="5"/><trkpt lat="45f" lon="5"><ele>1</ele></trkpt>"""
        val twice = """<trkpt lat="44.999" lon="5.5"/><trkpt lat="44.999" lon="5.5"/>"""
        assertEquals(6, parse(gpx("<trk><trkseg>$bad$twice${pts(5)}</trkseg></trk>")).segments[0].size)
    }

    @Test fun readsHeightsAmongOtherContent() {
        val r = parse(
            gpx(
                """<metadata><author><name>Me</name></author><name> Hike </name></metadata><wpt lat="1" lon="1"><name>W</name></wpt>
                <trk><extensions><name>Not this</name></extensions><trkseg><!-- a comment -->
                <trkpt lat="45" lon="5"><time>x</time><extensions><ele>7</ele></extensions><ele> 1<![CDATA[2]]>.5 </ele><ele>9</ele></trkpt>
                <trkpt lat="45.01" lon="5"><ele></ele></trkpt><trkpt lat="45.02" lon="5"><ele>NaN</ele></trkpt></trkseg></trk>""",
            ),
        )
        assertEquals("Hike", r.name)
        assertEquals(listOf(12.5, null, null), r.segments.single().map { it.ele })
    }

    @Test fun givesACodeForEachFailure() {
        for (bad in listOf(
            "not xml", "", "  \n", "<gpx><trk>", "<gpx><trk></gpx>", "<kml></kml>", "<gpx", gpx("<trk>&nope;</trk>"),
            gpx("<trk><trkseg>${pts(5)}</trkseg></trk>") + "<gpx></gpx>", "<?xml version=\"1.0\" encoding=\"nope\"?><gpx/>",
        )) assertEquals(GpxErrorCode.INVALID, code(bad), bad)
        assertEquals(GpxErrorCode.EMPTY, code(gpx("""<wpt lat="45" lon="5"/>""")))
        assertEquals(GpxErrorCode.TOO_SHORT, code(gpx("<trk>${seg(45.0 to 5.0, 45.0001 to 5.0)}</trk>")))
        assertEquals(GpxErrorCode.TOO_LONG, code(gpx("<trk><trkseg>${pts(800)}</trkseg></trk>")))
    }

    @Test fun refusesShortTracksThatSpanTheWorld() {
        // Across the date line: 200 m walked, 40,000 km once projected
        assertEquals(GpxErrorCode.TOO_LONG, code(gpx("<trk>${seg(45.0 to 179.999, 45.0 to -179.999)}</trk>")))
        // Two short walks on different continents
        val far = seg(45.0 to 5.0, 45.01 to 5.0) + seg(-30.0 to 140.0, -30.01 to 140.0)
        assertEquals(GpxErrorCode.TOO_LONG, code(gpx("<trk>$far</trk>")))
        val stages = seg(45.0 to 5.0, 45.01 to 5.0) + seg(45.5 to 5.5, 45.51 to 5.5)
        assertEquals(2, parse(gpx("<trk>$stages</trk>")).segments.size)
    }

    @Test fun respectsTheEncoding() {
        val body = "<gpx><trk><name>Œille à côté</name><trkseg>${pts(5)}</trkseg></trk></gpx>"
        fun name(encoding: String, start: String = "") =
            parse("$start<?xml version=\"1.0\" encoding=\"$encoding\"?>$body", charset(encoding.replace("UTF-16", "UTF-16LE"))).name
        assertEquals("Œille à côté", name("UTF-8"))
        assertEquals("Œille à côté", name("windows-1252"))
        assertEquals("Œille à côté", name("windows-1252", "\r\n "))
        assertEquals("Œille à côté", name("UTF-16", "\uFEFF"))
        assertEquals("Œille à côté", name("UTF-16", "\uFEFF\n"))
        assertEquals("Œille à côté", parse(body).name)
    }

    @Test fun neverExpandsEntitiesNorOpensFiles() {
        val secret = File.createTempFile("secret", ".txt").apply { writeText("SECRET") }
        try {
            for (entity in listOf("""<!ENTITY e SYSTEM "${secret.toURI()}">""", """<!ENTITY e "boom">""")) {
                val xml = "<!DOCTYPE gpx [$entity]><gpx><trk><name>&e;</name><trkseg>${pts(5)}</trkseg></trk></gpx>"
                assertEquals(GpxErrorCode.INVALID, code(xml))
            }
            // A document type alone is harmless
            assertNull(code("<!DOCTYPE gpx><gpx><trk><trkseg>${pts(5)}</trkseg></trk></gpx>"))
        } finally {
            secret.delete()
        }
    }

    @Test fun refusesHugeFilesWithoutReadingThemAll() {
        var read = 0L
        val endless = object : InputStream() {
            override fun read() = ' '.code.also { read++ }
            override fun read(b: ByteArray, off: Int, len: Int) = len.also { b.fill(' '.code.toByte(), off, off + len); read += len }
        }
        val start = "<gpx><trk>".byteInputStream()
        assertFailsWith<FileTooLargeException> { GpxReader.parse(SequenceInputStream(start, endless)) }
        assertTrue(read < GpxReader.MAX_BYTES + 100_000)
        assertFailsWith<FileTooLargeException> { GpxReader.parse(endless) }
    }

    @Test fun letsTheFaultOfTheStreamThrough() {
        val start = gpx("<trk><trkseg>${pts(500)}").removeSuffix("</gpx>").toByteArray().inputStream()
        val broken = object : FilterInputStream(start) {
            override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, len).also { if (it < 0) throw IOException("cut") }
        }
        assertEquals("cut", assertFailsWith<IOException> { GpxReader.parse(SequenceInputStream(Collections.enumeration(listOf(broken)))) }.message)
        val dead = object : InputStream() { override fun read(): Int = throw IOException("dead") }
        assertEquals("dead", assertFailsWith<IOException> { GpxReader.parse(dead) }.message)
    }

    @Test fun readsTheExample() {
        val r = File(System.getProperty("exampleGpx")!!).inputStream().use(GpxReader::parse)
        assertEquals("Dent de Crolles par le Pas de l'Œille", r.name)
        assertTrue(r.segments.single().size > 100)
        assertTrue(r.segments.single().all { it.ele != null })
    }
}
