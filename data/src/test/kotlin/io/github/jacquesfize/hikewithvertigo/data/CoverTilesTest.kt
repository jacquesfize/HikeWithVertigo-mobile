package io.github.jacquesfize.hikewithvertigo.data

import io.github.jacquesfize.hikewithvertigo.core.Cover
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class CoverTilesTest {
    @Test fun readsWhatCoversTheGround() = runBlocking {
        val tile = png(256, 256) { x, y -> if (y >= 128) 0 else if (x < 100) 0x126421FF else 0xBBB096FF }
        FakeWeb { bytes(tile) }.use { web ->
            val cover = CoverTiles(web.http()).coverTile(17, 67667, 47000)!!
            fun at(x: Int, y: Int) = Cover.entries[cover[y * 256 + x].toInt()]
            assertEquals(listOf(Cover.CONIFER, Cover.BARE, Cover.OTHER), listOf(at(99, 5), at(100, 5), at(5, 128)))
            val url = web.urls.single()
            assertTrue("LAYER=IGNF_COSIA_2021-2023" in url && "TILEMATRIXSET=PM_6_18" in url && "TILEROW=47000&TILECOL=67667" in url)
        }
    }

    @Test fun tellsNothingHereFromAFault() = runBlocking {
        FakeWeb { status(404) }.use { assertNull(CoverTiles(it.http()).coverTile(17, 1, 1)) }
        FakeWeb { status(503) }.use { web -> assertFailsWith<IOException> { CoverTiles(web.http()).coverTile(17, 1, 1) } }
        FakeWeb { bytes(png(8, 8) { _, _ -> 0xFF }) }.use { web -> assertFailsWith<IOException> { CoverTiles(web.http()).coverTile(17, 1, 1) } }
        Unit
    }
}
