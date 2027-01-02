package io.github.jacquesfize.hikewithvertigo.data

import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.TrekAnalysis
import io.github.jacquesfize.hikewithvertigo.core.closeMaps
import io.github.jacquesfize.hikewithvertigo.core.loadGrid
import io.github.jacquesfize.hikewithvertigo.core.loadPlants
import io.github.jacquesfize.hikewithvertigo.core.presetSettings
import io.github.jacquesfize.hikewithvertigo.core.runAnalysis
import io.github.jacquesfize.hikewithvertigo.core.scoreTrek
import io.github.jacquesfize.hikewithvertigo.core.sectionArea
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ROOM = 1L shl 40

/** An invented path of about 400 m along a cliff, near the first one or far from it. */
private fun gpx(shift: Double) = buildString {
    append("""<gpx version="1.1"><trk><name>Shift $shift</name><trkseg>""")
    for (i in 0..8) append("""<trkpt lat="${45.3 + i * 0.00045}" lon="${5.85 + shift}"><ele>1000</ele></trkpt>""")
    append("</trkseg></trk></gpx>")
}.toByteArray()

private const val OSM = """{"elements":[{"type":"way","id":1,"tags":{"highway":"path"},"geometry":[{"lat":45.29,"lon":5.85},{"lat":45.31,"lon":5.85}]}]}"""

/** A wall every 200 Mercator metres, so that sections are found anywhere. */
private fun heights(asked: Asked): MockResponse {
    val w = asked.url.queryParameter("WIDTH")!!.toInt()
    val h = asked.url.queryParameter("HEIGHT")!!.toInt()
    val (west, _, east) = asked.url.queryParameter("BBOX")!!.split(",").map { it.toDouble() }
    val body = ByteBuffer.allocate(w * h * 4).order(ByteOrder.LITTLE_ENDIAN)
    repeat(h) { for (x in 0 until w) body.putFloat(if (floor((west + (x + 0.5) * (east - west) / w) / 200).toLong() % 2 == 0L) 1000f else 900f) }
    return bytes(body.array())
}

@RunWith(RobolectricTestRunner::class)
class SavedHikesTest {
    private val root: File = File.createTempFile("hikes", "").apply { delete() }
    /** The storage is full above this many answers. */
    @Volatile private var most = Int.MAX_VALUE
    private val space = { if (answers().size >= most) 0L else ROOM }
    private val hikes = SavedHikes(root, space)
    /** Also read as ground cover: bushes. */
    private val tile = png(256, 256) { _, _ -> 0xB5C335FF }
    private var online = true
    /** Looks at a request before it is answered; an answer replaces the usual one. */
    private var before: (Asked) -> MockResponse? = { null }
    private lateinit var web: FakeWeb

    @BeforeTest fun start() {
        web = FakeWeb { asked ->
            if (!online) status(503) else before(asked) ?: when {
                asked.url.host.startsWith("overpass") -> text(OSM)
                asked.url.encodedPath == "/wms-r" -> heights(asked)
                else -> bytes(tile)
            }
        }
    }
    @AfterTest fun stop() {
        web.close()
        root.deleteRecursively()
    }

    private fun http() = web.http(offline = !online, store = hikes.answers)
    private fun saver() = HikeSaver(http(), hikes)
    private suspend fun open(gpx: ByteArray): TrekAnalysis =
        http().let { runAnalysis(GpxReader.parse(gpx.inputStream()), NetworkHeights(it), SavedOsm(hikes, OverpassClient(it))) }
    private suspend fun add(gpx: ByteArray, planned: Int = 100) =
        hikes.add(NewHike(gpx, "trail.gpx", "A path", 400.0, 200.0, presetSettings(), planned))
    private fun hike(id: String) = hikes.hikes.value.first { it.id == id }
    private fun answers() = File(root, "answers").walk().filter { it.isFile }.toList()
    private suspend fun save(gpx: ByteArray) = add(gpx).also { assertEquals(SaveResult.DONE, saver().download(it)) }

    @Test fun opensWithoutNetworkAndGivesTheSameResult() = runBlocking {
        val expected = open(gpx(0.0))
        assertTrue(scoreTrek(expected, presetSettings()).sections.isNotEmpty(), "the test needs a section")
        val id = save(gpx(0.0))
        assertTrue(hike(id).complete)
        online = false
        val before = web.asked.size
        val (name, bytes) = assertNotNull(hikes.gpx(id))
        assertEquals("trail.gpx", name)
        assertContentEquals(gpx(0.0), bytes)
        assertEquals(expected, open(bytes))
        // Every area of the 3D views too
        val maps = MapTiles(http())
        for (area in savedAreas(expected, presetSettings())) {
            for (layer in listOf(MapLayer.IGN, MapLayer.PHOTO)) {
                maps.load(layer, area.bounds, expected.origin, whole = true).recycle()
            }
            loadGrid(NetworkHeights(http()), area.bounds, expected.origin, area.cell)
        }
        for (section in scoreTrek(expected, presetSettings()).sections) {
            val bounds = sectionArea(expected, section).bounds
            for (sharp in closeMaps(expected, bounds)) maps.load(MapLayer.IGN, sharp, expected.origin, whole = true, close = true).recycle()
            assertTrue(loadPlants(NetworkHeights(http()), CoverTiles(http()), bounds, expected.origin, expected.samples).isNotEmpty())
        }
        assertEquals(before, web.asked.size)
        // As after a restart
        val again = SavedHikes(root, space).apply { refresh() }
        assertEquals(hikes.hikes.value, again.hikes.value)
    }

    @Test fun announcesWhatItWillDownloadWithoutNetwork() = runBlocking {
        val trek = open(gpx(0.0))
        val before = web.asked.size
        val estimate = saver().estimate(trek, presetSettings())
        assertEquals(before, web.asked.size)
        val id = add(gpx(0.0), estimate.answers)
        val seen = mutableListOf<Double>()
        saver().download(id) { synchronized(seen) { seen += it } }
        assertEquals(estimate.answers, answers().size)
        assertTrue(seen.all { it in 0.0..0.99 } && seen.max() > 0.95)
        assertEquals(0, saver().estimate(trek, presetSettings()).bytes)
    }

    @Test fun neverAsksForOpenStreetMapTilesNorForTheRoute() = runBlocking {
        save(gpx(0.0))
        assertTrue(web.asked.isNotEmpty())
        for (one in web.asked) {
            val url = one.url
            when (url.host) {
                "data.geopf.fr" -> if (url.encodedPath == "/wms-r") {
                    // Borders of a block fall on a grid that starts at the origin of the world map
                    val (west, south, east, north) = url.queryParameter("BBOX")!!.split(",").map { it.toDouble() }
                    val side = east - west
                    assertEquals(side, north - south, 0.01)
                    for (edge in listOf(west, south)) assertTrue(abs(edge / side - (edge / side).roundToLong()) < 1e-4, "$url")
                } else assertEquals("/wmts", url.encodedPath)
                "overpass-api.de" -> {
                    val query = java.net.URLDecoder.decode(one.request.body!!.utf8(), "UTF-8")
                    val corners = Regex("""\((-?[\d.]+),(-?[\d.]+),(-?[\d.]+),(-?[\d.]+)\)""").findAll(query).toList()
                    assertTrue(corners.isNotEmpty())
                    for (c in corners) for (v in c.groupValues.drop(1)) assertEquals(0L, (v.toDouble() * 100).roundToLong() % 2, "2 km squares: $v")
                    assertTrue(corners.all { c -> c.groupValues.drop(1).all { it.substringAfter('.').length == 2 } })
                }
                else -> error("Unexpected address $url")
            }
        }
    }

    @Test fun deletesOnlyWhatNoOtherHikeUses() = runBlocking {
        val first = save(gpx(0.0))
        val alone = answers().map { it.name }.toSet()
        val asked = web.asked.size
        val second = save(gpx(0.005))
        val both = answers().map { it.name }.toSet()
        assertTrue(web.asked.size - asked < asked, "shared answers are not asked for again")
        assertTrue(both.size < 2 * alone.size && both.size > alone.size)

        hikes.delete(first)
        assertEquals(listOf(second), hikes.hikes.value.map { it.id })
        assertTrue(hike(second).complete)
        assertTrue(answers().size < both.size)
        online = false
        assertEquals("Shift 0.005", open(gpx(0.005)).name)
        hikes.delete(second)
        assertEquals(emptyList(), answers())
        assertEquals(emptyList(), hikes.hikes.value)
    }

    @Test fun resumesAfterACutWithoutAskingTwice() = runBlocking {
        val id = add(gpx(0.0))
        val enough = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.Default) { saver().download(id) { if (it > 0.1) enough.complete(Unit) } }
        withTimeout(20_000) { enough.await() }
        job.cancelAndJoin()
        // As after a killed app: a line cut in the middle, and a draft
        File(root, "hikes/$id/needs.txt").appendText("abc")
        File(root, "tmp").mkdirs()
        File(root, "tmp/draft").writeText("half")

        val again = SavedHikes(root, space)
        again.refresh()
        assertFalse(again.hikes.value.single().complete)
        val kept = answers().size
        assertTrue(kept > 0)
        web.asked.clear()
        assertEquals(SaveResult.DONE, HikeSaver(web.http(store = again.answers), again).download(id))
        assertTrue(again.hikes.value.single().complete)
        assertEquals(answers().size - kept, web.asked.count { it.url.host == "data.geopf.fr" })
        assertFalse(File(root, "tmp/draft").exists())
    }

    @Test fun staysIncompleteUntilTheFaultPasses() = runBlocking {
        fun noOsm(asked: Asked) = if (asked.url.host.startsWith("overpass")) status(504) else null
        before = { if (it.url.encodedPath == "/wmts" && it.url.queryParameter("TILEROW")!!.toInt() % 5 == 0) status(503) else noOsm(it) }
        val id = add(gpx(0.0))
        assertEquals(SaveResult.INCOMPLETE, saver().download(id))
        assertFalse(hike(id).complete)
        assertEquals(SaveFault.NETWORK, hike(id).fault)
        before = ::noOsm
        assertEquals(SaveResult.INCOMPLETE, saver().download(id), "cables and ladders are part of the hike")
        assertFalse(hike(id).complete)
        before = { null }
        assertEquals(SaveResult.DONE, saver().download(id))
        assertTrue(hike(id).complete)
        assertNull(hike(id).fault)
    }

    @Test fun downloadsAgainWhatIsDamaged() = runBlocking {
        val expected = open(gpx(0.0))
        val id = save(gpx(0.0))
        assertTrue(hikes.verify(id))
        val (one, two, three) = answers().filter { it.length() > 1000 }
        one.writeBytes(one.readBytes().also { it[500] = (it[500] + 1).toByte() })
        two.writeBytes(two.readBytes().copyOf(700))
        three.writeBytes(ByteArray(0))
        File(root, "hikes/$id").listFiles()!!.single { it.name.startsWith("osm-") }.writeText("{")
        // Never shown as good, and the network is asked instead
        assertEquals(expected, open(gpx(0.0)))
        assertFalse(hikes.verify(id))
        assertEquals(4, hike(id).missing)
        web.asked.clear()
        assertEquals(SaveResult.DONE, saver().download(id))
        assertEquals(4, web.asked.size)
        assertTrue(hikes.verify(id))
    }

    @Test fun tellsWhenTheTerrainOfAnAnalysisHasGaps() = runBlocking {
        save(gpx(0.0))
        online = false
        suspend fun watch(): WatchedHeights {
            val heights = WatchedHeights(NetworkHeights(http()))
            attempt { runAnalysis(GpxReader.parse(gpx(0.0).inputStream()), heights, SavedOsm(hikes) { null }) }
            return heights
        }
        assertNull(watch().fault)
        // The analysis asks for the largest blocks
        val size = answers().maxOf { it.length() }
        answers().filter { it.length() == size }.forEach { it.delete() }
        assertTrue(watch().fault != null)
    }

    @Test fun aSavedAnswerThatCannotBeReadDoesNotHideTheNetwork() = runBlocking {
        val url = "https://data.geopf.fr/wmts?FORMAT=image/png"
        val id = add(gpx(0.0))
        hikes.keepAnswer(id, hikes.key(url), StoredAnswer(200, "<error/>".toByteArray()), listed = false)
        val read = { body: ByteArray -> if (body.size < 100) throw IOException("bad") else body.size }
        assertEquals(tile.size, http().get(url, 2000, retry = false, read = read))
        assertFalse(hikes.has(url))
    }

    @Test fun stopsOnAFullStorageAndKeepsTheOtherHikes() = runBlocking {
        val first = save(gpx(0.0))
        val second = add(gpx(0.1))
        most = answers().size + 5
        assertEquals(SaveResult.STORAGE, saver().download(second))
        assertFalse(hike(second).complete)
        assertTrue(hike(first).complete)
        assertFailsWith<IOException> { add(gpx(0.2)) }
        assertEquals(2, hikes.hikes.value.size)
        most = Int.MAX_VALUE
        assertEquals(SaveResult.DONE, saver().download(second))
        assertTrue(hike(second).complete)
    }

    @Test fun aHikeDeletedMeanwhileDoesNotComeBack() = runBlocking {
        val id = add(gpx(0.0))
        val job = launch(Dispatchers.Default) {
            assertEquals(SaveResult.GONE, saver().download(id) { runBlocking { if (hikes.hikes.value.isNotEmpty()) hikes.delete(id) } })
        }
        withTimeout(20_000) { job.join() }
        assertEquals(emptyList(), hikes.hikes.value)
        assertEquals(emptyList(), answers())
        assertEquals(SaveResult.GONE, saver().download(id))
    }

    @Test fun aCompleteHikeIsNotReplacedByAnUnfinishedOne() = runBlocking {
        val id = save(gpx(0.0))
        assertEquals(id, add(gpx(0.0)))
        assertTrue(hike(id).complete)
        assertNull(hikes.gpx("../../secret"))
    }

    @Test fun aDamagedDescriptionCanStillBeCompleted() = runBlocking {
        val id = save(gpx(0.0))
        File(root, "hikes/$id/hike.json").writeText("{\"for")
        hikes.refresh()
        assertFalse(hike(id).complete)
        assertEquals(SaveResult.DONE, saver().download(id))
        assertTrue(hike(id).complete)
        File(root, "hikes/$id/trail.gpx").appendText(" ")
        assertNull(hikes.gpx(id), "an altered route must not be shown")
    }
}
