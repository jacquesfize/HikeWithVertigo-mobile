package io.github.jacquesfize.hikewithvertigo.data

import io.github.jacquesfize.hikewithvertigo.core.CoverSource
import io.github.jacquesfize.hikewithvertigo.core.coverOf
import kotlinx.coroutines.sync.withPermit
import java.io.IOException

private const val TILE = 256
/** The next edition, 2024-2026, still lacks whole regions. */
private val ADDRESS = wmts("IGNF_COSIA_2021-2023", "image/png", "PM_6_18")
private val ABSENT = setOf(404)

/** What covers the ground, read from the colours of the CoSIA map. */
class CoverTiles(private val http: Http) : CoverSource {
    override suspend fun coverTile(z: Int, x: Int, y: Int): ByteArray? = http.limits.ignMaps.withPermit {
        try {
            http.get(ADDRESS(z, x, y), TILE_TIMEOUT, absent = ABSENT, read = ::readCover)
        } catch (e: HttpException) {
            if (e.status in ABSENT) null else throw e
        }
    }

    /** Only requests the tile, so that a recorder keeps it. */
    suspend fun fetch(z: Int, x: Int, y: Int) = http.limits.ignMaps.withPermit {
        http.get(ADDRESS(z, x, y), TILE_TIMEOUT, absent = ABSENT) { readTile(it).recycle() }
    }
}

private fun readCover(png: ByteArray): ByteArray {
    val image = readTile(png)
    try {
        if (image.width != TILE || image.height != TILE) throw IOException("Unexpected ground cover tile")
        val pixels = IntArray(TILE * TILE).also { image.getPixels(it, 0, TILE, 0, 0, TILE, TILE) }
        // Neighbours are nearly always alike
        var last = pixels[0]
        var cover = coverOf(last).ordinal.toByte()
        return ByteArray(pixels.size) {
            if (pixels[it] != last) {
                last = pixels[it]
                cover = coverOf(last).ordinal.toByte()
            }
            cover
        }
    } finally {
        image.recycle()
    }
}
