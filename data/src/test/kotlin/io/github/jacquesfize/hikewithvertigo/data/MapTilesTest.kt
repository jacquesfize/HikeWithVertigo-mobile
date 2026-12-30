package io.github.jacquesfize.hikewithvertigo.data

import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.LonLat
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.planTiles
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private val ORIGIN = LonLat(5.85, 45.308)
private val AREA = Bounds(-900.0, -500.0, 900.0, 500.0)
private const val GAP = 0xFFE9EEF0.toInt()

@RunWith(RobolectricTestRunner::class)
class MapTilesTest {
    private class Tile(val z: Int, val x: Int, val y: Int)
    private fun tile(asked: Asked): Tile {
        val url = asked.url
        fun number(name: String) = url.queryParameter(name)!!.toInt()
        if (url.host == "data.geopf.fr") return Tile(number("TILEMATRIX"), number("TILECOL"), number("TILEROW"))
        val (z, x, y) = url.encodedPath.removeSuffix(".png").trim('/').split('/').map { it.toInt() }
        return Tile(z, x, y)
    }
    /** Red goes up eastwards and green southwards, continuous from tile to tile, so a misplaced one shows. */
    private fun ramp(t: Tile, step: Int) = bytes(png(256, 256) { x, y ->
        val red = (t.x % 4 * 256 + x) / step % 256
        val green = (t.y % 4 * 256 + y) / step % 256
        (red.toLong() shl 24) or (green.toLong() shl 16) or 0xFF
    })
    private fun plain(rgb: Long) = bytes(png(256, 256) { _, _ -> rgb shl 8 or 0xFF })

    @Test fun plansWithinTheTileBudgetAndZoomLimit() {
        val wide = planTiles(Bounds(650000.0, 5660000.0, 660000.0, 5668000.0), 4096, 19, 40)
        assertTrue(wide.count <= 40)
        assertEquals(19, planTiles(Bounds(0.0, 0.0, 10.0, 10.0), 4096, 19, 40).z)
        assertEquals(0, planTiles(Bounds(-2e7, -2e7, 2e7, 2e7), 100, 19, 40).z)
    }

    @Test fun placesTilesWithoutSeams() = runBlocking {
        // 8 grey levels per tile at one level per 32 pixels: neighbours differ by one level at most
        FakeWeb { ramp(tile(it), 8) }.use { web ->
            val image = MapTiles(web.http()).load(MapLayer.IGN, AREA, ORIGIN)
            assertEquals(2048, max(image.width, image.height))
            assertTrue(abs(image.width / image.height.toDouble() - 1.8) < 0.01)
            for (y in 0 until image.height step 3) {
                var before = image.getPixel(0, y)
                for (x in 1 until image.width) {
                    val here = image.getPixel(x, y)
                    val red = ((here shr 16 and 0xFF) - (before shr 16 and 0xFF)).mod(128)
                    assertTrue(red <= 1, "jump of $red at $x, $y")
                    assertEquals(0, here and 0xFF, "gap at $x, $y")
                    before = here
                }
            }
            assertTrue(web.mostParallel <= 6)
            assertEquals(web.urls.size, web.urls.toSet().size)
        }
    }

    @Test fun usesThePartOfTheTileAbove() = runBlocking {
        // Same place, drawn from fine tiles or, for one in three, from the coarser tile above
        fun draw(holes: Boolean) = FakeWeb { asked ->
            val t = tile(asked)
            val fine = t.z == 17
            if (holes && fine && (t.x + t.y) % 3 == 0) status(404)
            else bytes(png(256, 256) { x, y ->
                val scale = if (fine) 1 else 2
                val red = (t.x * 256 + x) * scale / 8 % 256
                val green = (t.y * 256 + y) * scale / 8 % 256
                (red.toLong() shl 24) or (green.toLong() shl 16) or 0xFF
            })
        }.use { web -> runBlocking { MapTiles(web.http()).load(MapLayer.IGN, AREA, ORIGIN, whole = true) } to web }
        val (expected, _) = draw(false)
        val (image, web) = draw(true)
        assertTrue(web.asked.any { tile(it).z == 16 })
        for (y in 0 until image.height step 7) for (x in 0 until image.width step 7) {
            for (shift in listOf(16, 8)) {
                val gap = ((image.getPixel(x, y) shr shift and 0xFF) - (expected.getPixel(x, y) shr shift and 0xFF)).mod(256)
                assertTrue(gap <= 1 || gap == 255, "$gap at $x, $y")
            }
        }
    }

    @Test fun leavesGapsUnlessTheWholeIsAsked() = runBlocking {
        var first: Tile? = null
        fun answer(asked: Asked): MockResponse = tile(asked).let { t ->
            synchronized(this@MapTilesTest) {
                val f = first ?: t.also { first = it }
                // This tile and those above it
                val up = f.z - t.z
                if (t.x == f.x shr up && t.y == f.y shr up) status(404) else plain(0x102030)
            }
        }
        FakeWeb(::answer).use { web ->
            val image = MapTiles(web.http()).load(MapLayer.PHOTO, AREA, ORIGIN)
            val colours = IntArray(image.width * image.height).also { image.getPixels(it, 0, image.width, 0, 0, image.width, image.height) }.toSet()
            assertEquals(setOf(GAP, 0xFF102030.toInt()), colours)
            assertTrue(web.urls.all { "ORTHOIMAGERY.ORTHOPHOTOS" in it && "image/jpeg" in it })
            assertFailsWith<IOException> { MapTiles(web.http()).load(MapLayer.PHOTO, AREA, ORIGIN, whole = true) }
        }
        FakeWeb { status(404) }.use { web ->
            assertFailsWith<IOException> { MapTiles(web.http()).load(MapLayer.IGN, AREA, ORIGIN) }
        }
        Unit
    }

    @Test fun sparesOpenStreetMap() = runBlocking {
        FakeWeb { Thread.sleep(10); plain(0x102030) }.use { web ->
            val tiles = MapTiles(web.http())
            assertFailsWith<IllegalArgumentException> { tiles.fetch(MapLayer.OSM, AREA, ORIGIN) }
            assertEquals(0, web.asked.size)
            tiles.load(MapLayer.OSM, AREA, ORIGIN)
            assertTrue(web.asked.size in 10..40)
            assertEquals(2, web.mostParallel)
            assertTrue(web.urls.all { Regex("https://tile\\.openstreetmap\\.org/\\d+/\\d+/\\d+\\.png").matches(it) })
        }
    }

    @Test fun savesWhatIsDrawn() = runBlocking {
        FakeWeb { plain(0x102030) }.use { web ->
            val saved = MemoryAnswers()
            val http = web.http(store = saved)
            MapTiles(http.recording(saved)).fetch(MapLayer.IGN, AREA, ORIGIN)
            val count = web.asked.size
            assertEquals(listOf(count, 0), listOf(saved.stored, saved.missing))
            MapTiles(http).load(MapLayer.IGN, AREA, ORIGIN, whole = true)
            assertEquals(count, web.asked.size)
        }
    }
}
