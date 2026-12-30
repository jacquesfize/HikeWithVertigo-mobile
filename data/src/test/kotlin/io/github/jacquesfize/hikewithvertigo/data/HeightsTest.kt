package io.github.jacquesfize.hikewithvertigo.data

import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.IgnModel
import io.github.jacquesfize.hikewithvertigo.core.decodeTerrarium
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private fun bil(vararg heights: Float): ByteArray =
    ByteBuffer.allocate(heights.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply { heights.forEach(::putFloat) }.array()

private fun block(index: Int) = Bounds(650_000.0 + index, 5_660_000.0, 650_001.0 + index, 5_660_001.0)

@RunWith(RobolectricTestRunner::class)
class HeightsTest {
    private suspend fun NetworkHeights.one(index: Int = 0) = ignBlock(IgnModel.LIDAR, block(index), 2, 1)

    @Test fun decodesBothFormats() {
        assertContentEquals(floatArrayOf(1234.5f, Float.NaN), readBil(bil(1234.5f, -99999f), 2))
        assertFailsWith<IOException> { readBil(ByteArray(4), 2) }
        assertContentEquals(
            floatArrayOf(1234.5f, Float.NaN, Float.NaN), decodeTerrarium(intArrayOf(0xFF84D280.toInt(), 0xFF000000.toInt(), 0)),
        )
    }

    @Test fun readsColoursUnchanged() {
        // Every red from 125 to 160, all greens and blues, and see-through pixels whose colours must survive
        fun rgb(x: Int, y: Int) = (125L + y % 36 shl 16) or (x.toLong() shl 8) or ((x * 7 + y) % 256).toLong()
        val image = png(256, 256) { x, y -> (rgb(x, y) shl 8) or (if (y < 128) 255L else if (x == 0) 0L else 100L) }
        val heights = readTerrarium(image)
        for (y in 0 until 256) for (x in 0 until 256) {
            val expected = if (y >= 128 && x == 0) Float.NaN else (rgb(x, y) / 256.0 - 32768).toFloat()
            assertEquals(expected, heights[y * 256 + x], "$x $y")
        }
        assertFailsWith<IOException> { readTerrarium(png(8, 8) { _, _ -> 255 }) }
        assertFailsWith<IOException> { readTerrarium("<html>".toByteArray()) }
    }

    @Test fun asksIgnLikeTheWebApp() = runBlocking {
        FakeWeb { bytes(bil(500f, -9999f)) }.use { web ->
            val source = NetworkHeights(web.http())
            assertContentEquals(floatArrayOf(500f, Float.NaN), source.one())
            source.ignBlock(IgnModel.RGE, block(0), 2, 1)
            assertEquals(
                "https://data.geopf.fr/wms-r?SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap" +
                    "&LAYERS=IGNF_LIDAR-HD_MNT_ELEVATION.ELEVATIONGRIDCOVERAGE.LAMB93&STYLES=&CRS=EPSG%3A3857" +
                    "&BBOX=650000.000%2C5660000.000%2C650001.000%2C5660001.000&WIDTH=2&HEIGHT=1&FORMAT=image%2Fx-bil%3Bbits%3D32",
                web.urls[0],
            )
            assertEquals("ELEVATION.ELEVATIONGRIDCOVERAGE.HIGHRES", web.asked[1].url.queryParameter("LAYERS"))
            // Both now in memory
            source.one()
            assertEquals(2, web.asked.size)
        }
    }

    @Test fun limitsParallelBlocks() = runBlocking {
        FakeWeb { Thread.sleep(60); bytes(bil(1f, 2f)) }.use { web ->
            val source = NetworkHeights(web.http())
            List(20) { async(Dispatchers.Default) { source.one(it) } }.awaitAll()
            assertEquals(20, web.asked.size)
            assertEquals(6, web.mostParallel)
        }
    }

    @Test fun sharesABlockAndSurvivesOneCancelledCaller() = runBlocking {
        val asked = CountDownLatch(1)
        val go = CountDownLatch(1)
        FakeWeb { asked.countDown(); go.await(5, TimeUnit.SECONDS); bytes(bil(1f, 2f)) }.use { web ->
            val source = NetworkHeights(web.http())
            val first = async(Dispatchers.Default) { source.one() }
            asked.await()
            val second = async(Dispatchers.Default) { source.one() }
            delay(100)
            first.cancelAndJoin()
            go.countDown()
            assertContentEquals(floatArrayOf(1f, 2f), second.await())
            assertEquals(1, web.asked.size)
        }
    }

    @Test fun stopsWhenEveryCallerIsCancelledThenStartsAgain() = runBlocking {
        val asked = CountDownLatch(1)
        FakeWeb {
            if (asked.count > 0) { asked.countDown(); Thread.sleep(1500) }
            bytes(bil(1f, 2f))
        }.use { web ->
            val source = NetworkHeights(web.http())
            val jobs = List(2) { async(Dispatchers.Default) { source.one() } }
            asked.await()
            delay(100)
            jobs.forEach { it.cancelAndJoin() }
            withTimeout(1000) { while (web.client.dispatcher.runningCallsCount() > 0) delay(5) }
            assertContentEquals(floatArrayOf(1f, 2f), source.one())
            assertEquals(2, web.asked.size)
        }
    }

    @Test fun cancelledJobsLeaveTheQueue() = runBlocking {
        val go = CountDownLatch(1)
        FakeWeb { go.await(5, TimeUnit.SECONDS); bytes(bil(1f, 2f)) }.use { web ->
            val source = NetworkHeights(web.http())
            val running = List(6) { async(Dispatchers.Default) { source.one(it) } }
            withTimeout(3000) { while (web.asked.size < 6) delay(5) }
            val waiting = async(Dispatchers.Default) { source.one(100) }
            val last = async(Dispatchers.Default) { source.one(101) }
            delay(100)
            waiting.cancelAndJoin()
            go.countDown()
            (running + last).awaitAll()
            assertEquals(7, web.asked.size)
            assertTrue(web.urls.none { "650100.000" in it })
        }
    }

    @Test fun doesNotRememberAFailure() = runBlocking {
        var up = false
        FakeWeb { if (up) bytes(bil(1f, 2f)) else text("<ServiceException/>") }.use { web ->
            val source = NetworkHeights(web.http(offline = true))
            assertFailsWith<IOException> { source.one() }
            up = true
            assertContentEquals(floatArrayOf(1f, 2f), source.one())
        }
    }

    @Test fun remembersAbsentTilesOnly() = runBlocking {
        val tile = png(256, 256) { _, _ -> 0x84D280FF }
        FakeWeb {
            when (it.url.encodedPath.substringAfterLast('/')) {
                "1.png" -> status(403)
                "2.png" -> status(404)
                "3.png" -> status(503)
                else -> bytes(tile)
            }
        }.use { web ->
            val source = NetworkHeights(web.http(offline = true))
            repeat(2) {
                assertNull(source.terrariumTile(15, 7, 1))
                assertNull(source.terrariumTile(15, 7, 2))
            }
            assertEquals(2, web.asked.size)
            repeat(2) { assertFailsWith<HttpException> { source.terrariumTile(15, 7, 3) } }
            assertEquals(4, web.asked.size)
            val heights = assertNotNull(source.terrariumTile(15, 7, 4))
            assertEquals(256 * 256, heights.size)
            assertEquals(setOf(1234.5f), heights.toSet())
            assertSame(heights, source.terrariumTile(15, 7, 4))
            assertEquals("https://s3.amazonaws.com/elevation-tiles-prod/terrarium/15/7/4.png", web.urls.last())
        }
    }

    @Test fun boundsMemoryInBytes() {
        val cache = HeightCache(10_100)
        for (i in 0 until 5) cache["$i"] = FloatArray(500)
        assertNull(cache["0"])
        assertNotNull(cache["1"])
        cache["5"] = FloatArray(500)
        // 1 was just used, so 2 leaves
        assertNull(cache["2"])
        assertNotNull(cache["1"])
        cache["1"] = FloatArray(10)
        assertTrue(cache.bytes <= 10_100)
        cache["huge"] = FloatArray(5000)
        assertEquals(0, cache.bytes)
        for (i in 0 until 1000) cache["absent $i"] = FloatArray(0)
        assertTrue(cache.bytes in 1..10_100)
    }
}
