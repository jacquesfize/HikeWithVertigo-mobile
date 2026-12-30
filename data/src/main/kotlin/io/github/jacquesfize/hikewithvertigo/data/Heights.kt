package io.github.jacquesfize.hikewithvertigo.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.HeightSource
import io.github.jacquesfize.hikewithvertigo.core.IgnModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val IGN = "https://data.geopf.fr/wms-r"
private const val TERRARIUM = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium"
/** IGN can take 20 s when busy; giving up would silently mean coarser terrain. */
private const val IGN_TIMEOUT = 45_000L
private const val TERRARIUM_TIMEOUT = 20_000L
/** S3 answers either of these for tiles that do not exist. */
private val ABSENT = setOf(403, 404)
private const val TILE = 256
/** Stands for a tile that does not exist, in the memory cache. */
private val NOTHING = FloatArray(0)

private val IgnModel.layer
    get() = when (this) {
        IgnModel.LIDAR -> "IGNF_LIDAR-HD_MNT_ELEVATION.ELEVATIONGRIDCOVERAGE.LAMB93"
        IgnModel.RGE -> "ELEVATION.ELEVATIONGRIDCOVERAGE.HIGHRES"
    }

/**
 * Heights from IGN and the world tiles. The arrays given out are shared with the memory cache: never change them.
 * @param cacheBytes memory for all heights together. A whole IGN block of 512 x 512 takes 1 MB.
 */
class NetworkHeights(private val http: Http, cacheBytes: Long = 48L * 1024 * 1024) : HeightSource {
    private val cache = HeightCache(cacheBytes)
    private val pending = SharedJobs<FloatArray>()

    override suspend fun ignBlock(model: IgnModel, mercator: Bounds, width: Int, height: Int): FloatArray =
        heights(ignUrl(model, mercator, width, height), http.limits.ignHeights) { url ->
            http.get(url, IGN_TIMEOUT) { decodeBil(it, width * height) }
        }

    override suspend fun terrariumTile(z: Int, x: Int, y: Int): FloatArray? =
        heights("$TERRARIUM/$z/$x/$y.png", http.limits.terrarium) { url ->
            try {
                http.get(url, TERRARIUM_TIMEOUT, absent = ABSENT, read = ::readTerrarium)
            } catch (e: HttpException) {
                // Other faults must not be remembered
                if (e.status in ABSENT) NOTHING else throw e
            }
        }.takeIf { it !== NOTHING }

    private suspend fun heights(url: String, limit: Semaphore, load: suspend (String) -> FloatArray): FloatArray =
        cache[url] ?: pending.run(url) {
            // It may have arrived between the two lookups
            cache[url] ?: limit.withPermit { load(url) }.also { cache[url] = it }
        }
}

internal fun ignUrl(model: IgnModel, m: Bounds, width: Int, height: Int): String {
    // Exact decimals as in the web app: the address is also the key of the saved answer
    fun metres(v: Double) = BigDecimal(v).setScale(3, RoundingMode.HALF_UP).toPlainString()
    val query = listOf(
        "SERVICE" to "WMS", "VERSION" to "1.3.0", "REQUEST" to "GetMap", "LAYERS" to model.layer, "STYLES" to "",
        "CRS" to "EPSG:3857", "BBOX" to listOf(m.minX, m.minY, m.maxX, m.maxY).joinToString(",", transform = ::metres),
        "WIDTH" to "$width", "HEIGHT" to "$height", "FORMAT" to "image/x-bil;bits=32",
    )
    return "$IGN?" + query.joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }
}

/** Both services mark unknown ground with impossible heights. */
private fun clean(h: Float) = if (h > -1000 && h < 9000) h else Float.NaN

internal fun decodeBil(bytes: ByteArray, cells: Int): FloatArray {
    // IGN reports its errors as a text, with a normal status
    if (bytes.size != cells * 4) throw IOException("Unexpected IGN answer")
    val values = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
    return FloatArray(cells) { clean(values[it]) }
}

/** Heights are written in the colours: 256 R + G + B / 256 - 32768. */
internal fun decodeTerrarium(argb: IntArray) = FloatArray(argb.size) { i ->
    val colour = argb[i]
    if (colour ushr 24 == 0) Float.NaN else clean((colour and 0xFFFFFF) / 256f - 32768)
}

internal fun readTerrarium(png: ByteArray): FloatArray {
    val options = BitmapFactory.Options().apply {
        inPremultiplied = false
        inScaled = false
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val image = BitmapFactory.decodeByteArray(png, 0, png.size, options) ?: throw IOException("Unreadable height tile")
    try {
        // getPixels converts any other colour space to sRGB, which would silently change the heights
        if (image.width != TILE || image.height != TILE || image.colorSpace != ColorSpace.get(ColorSpace.Named.SRGB)) {
            throw IOException("Unexpected height tile")
        }
        return decodeTerrarium(IntArray(TILE * TILE).also { image.getPixels(it, 0, TILE, 0, 0, TILE, TILE) })
    } finally {
        image.recycle()
    }
}

/** Keeps the most recently used heights, up to a size: blocks go from 64 KB to 1 MB, so a count would not do. */
internal class HeightCache(private val maxBytes: Long) {
    private val items = LinkedHashMap<String, FloatArray>(64, 0.75f, true)
    var bytes = 0L
        private set

    // The constant is about what an address costs, so that absent tiles are bounded too
    private fun cost(heights: FloatArray) = heights.size * 4L + 512

    @Synchronized operator fun get(key: String): FloatArray? = items[key]

    @Synchronized operator fun set(key: String, heights: FloatArray) {
        items.put(key, heights)?.let { bytes -= cost(it) }
        bytes += cost(heights)
        val oldest = items.values.iterator()
        while (bytes > maxBytes && oldest.hasNext()) {
            bytes -= cost(oldest.next())
            oldest.remove()
        }
    }
}

/**
 * Runs one job per key, shared by everyone asking meanwhile. The job belongs to none of them: it stops only
 * when all have been cancelled.
 */
internal class SharedJobs<T> {
    private class Shared<T>(val job: Deferred<T>) { var waiters = 0 }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val running = mutableMapOf<String, Shared<T>>()

    suspend fun run(key: String, job: suspend () -> T): T {
        val shared = synchronized(running) {
            running.getOrPut(key) { Shared(scope.async(start = CoroutineStart.LAZY) { job() }) }.also { it.waiters++ }
        }
        try {
            return shared.job.await()
        } finally {
            synchronized(running) {
                // A finished job is left at once: a failure must not be handed to later callers
                if (--shared.waiters == 0 || shared.job.isCompleted) {
                    if (running[key] === shared) running.remove(key)
                    shared.job.cancel()
                }
            }
        }
    }
}
