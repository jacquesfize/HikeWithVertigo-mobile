package io.github.jacquesfize.hikewithvertigo.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.LonLat
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.longestSide
import io.github.jacquesfize.hikewithvertigo.core.toMercatorBounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val WORLD = 2 * PI * 6378137
private const val TILE = 256
/** Longest side of a map image. */
private const val MAX_PIXELS = 2048
private const val TILE_TIMEOUT = 15_000L
private val ABSENT = setOf(404)
private val BACKGROUND = 0xFFE9EEF0.toInt()

private fun wmts(layer: String, format: String) = { z: Int, x: Int, y: Int ->
    "https://data.geopf.fr/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=$layer&STYLE=normal&FORMAT=$format" +
        "&TILEMATRIXSET=PM&TILEMATRIX=$z&TILEROW=$y&TILECOL=$x"
}

private enum class TileSource(
    val url: (z: Int, x: Int, y: Int) -> String,
    val maxZoom: Int,
    /** Most tiles for one image; the zoom drops until it fits. */
    val maxTiles: Int,
    val limit: (Limits) -> Semaphore,
) {
    // Above 17 the plan has no hillshading any more: bare slopes would turn plain white
    IGN(wmts("GEOGRAPHICALGRIDSYSTEMS.PLANIGNV2", "image/png"), 17, 120, Limits::ignMaps),
    PHOTO(wmts("ORTHOIMAGERY.ORTHOPHOTOS", "image/jpeg"), 19, 120, Limits::ignMaps),
    OSM({ z, x, y -> "https://tile.openstreetmap.org/$z/$x/$y.png" }, 19, 40, Limits::osmTiles),
}

private val MapLayer.source
    get() = when (this) {
        MapLayer.IGN -> TileSource.IGN
        MapLayer.PHOTO -> TileSource.PHOTO
        MapLayer.OSM -> TileSource.OSM
    }

/** Tiles x0..x1 by y0..y1 at zoom [z], each [size] Mercator metres wide. */
internal class TilePlan(val z: Int, val size: Double, val x0: Int, val x1: Int, val y0: Int, val y1: Int) {
    val count get() = (x1 - x0 + 1) * (y1 - y0 + 1)
}

/** Tile range and zoom for an area, about one tile pixel per image pixel. */
internal fun planTiles(m: Bounds, pixels: Int, maxZoom: Int, maxTiles: Int): TilePlan {
    var z = min(maxZoom, max(0, ceil(log2((WORLD / TILE) * (pixels / m.longestSide)) - 0.4).toInt()))
    while (true) {
        val size = WORLD / (1 shl z)
        fun index(v: Double) = floor(v / size).toInt().coerceIn(0, (1 shl z) - 1)
        val plan = TilePlan(
            z, size, index(m.minX + WORLD / 2), index(m.maxX + WORLD / 2), index(WORLD / 2 - m.maxY), index(WORLD / 2 - m.minY),
        )
        if (z == 0 || plan.count <= maxTiles) return plan
        z--
    }
}

/** Map images made of standard tiles. */
class MapTiles(private val http: Http) {
    /**
     * Draws the tiles covering the bounds on one image whose edges match them exactly (top = north).
     * Missing tiles leave gaps, unless [whole] is asked for. Throws when nothing, or not the whole, could be loaded.
     */
    suspend fun load(layer: MapLayer, bounds: Bounds, origin: LonLat, whole: Boolean = false): Bitmap = withContext(Dispatchers.Default) {
        val m = toMercatorBounds(bounds, origin)
        val source = layer.source
        val plan = planTiles(m, MAX_PIXELS, source.maxZoom, source.maxTiles)
        val spanX = m.maxX - m.minX
        val spanY = m.maxY - m.minY
        // Never larger than what the tiles can fill
        val scale = min(MAX_PIXELS / m.longestSide, TILE / plan.size * 2)
        val image = Bitmap.createBitmap(
            max(1, (spanX * scale).roundToInt()), max(1, (spanY * scale).roundToInt()), Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(image)
        canvas.drawColor(BACKGROUND)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        fun px(x: Int) = ((x * plan.size - WORLD / 2 - m.minX) / spanX * image.width).roundToInt()
        fun py(y: Int) = ((m.maxY - (WORLD / 2 - y * plan.size)) / spanY * image.height).roundToInt()

        val results = eachTile(source, plan) { x, y ->
            val (tile, up) = tileOrParent(source, plan.z, x, y)
            // Part of the parent tile covering this one; the whole image when up is 0
            val part = tile.width shr up
            val sx = x % (1 shl up) * part
            val sy = y % (1 shl up) * part
            // Shared rounded edges, so no seams show between tiles
            val place = Rect(px(x), py(y), px(x + 1), py(y + 1))
            synchronized(canvas) { canvas.drawBitmap(tile, Rect(sx, sy, sx + part, sy + part), place, paint) }
            tile.recycle()
        }
        val faults = results.mapNotNull { it.exceptionOrNull() }
        if (faults.isNotEmpty() && (whole || faults.size == results.size)) {
            throw IOException("${faults.size} $layer tiles could not be loaded", faults.first())
        }
        image
    }

    /**
     * Requests the tiles [load] would draw, so that a recorder keeps them; failures are told to the recorder only.
     * Refuses OpenStreetMap, whose policy forbids it.
     */
    suspend fun fetch(layer: MapLayer, bounds: Bounds, origin: LonLat) {
        require(layer != MapLayer.OSM) { "OpenStreetMap tiles must not be downloaded in advance" }
        val source = layer.source
        val plan = planTiles(toMercatorBounds(bounds, origin), MAX_PIXELS, source.maxZoom, source.maxTiles)
        eachTile(source, plan) { x, y -> tileOrParent(source, plan.z, x, y).first.recycle() }
    }

    private suspend fun eachTile(source: TileSource, plan: TilePlan, job: suspend (x: Int, y: Int) -> Unit): List<Result<Unit>> =
        coroutineScope {
            val limit = source.limit(http.limits)
            (plan.y0..plan.y1).flatMap { y ->
                (plan.x0..plan.x1).map { x -> async { attempt { limit.withPermit { job(x, y) } } } }
            }.awaitAll()
        }

    /** A tile that keeps failing is replaced by the coarser one above, blurry but not a hole. */
    private suspend fun tileOrParent(source: TileSource, z: Int, x: Int, y: Int): Pair<Bitmap, Int> {
        var up = 0
        while (true) {
            attempt { http.get(source.url(z - up, x shr up, y shr up), TILE_TIMEOUT, absent = ABSENT, read = ::readTile) }
                .onSuccess { return it to up }
                .onFailure { if (up == 2 || up == z) throw it }
            up++
        }
    }
}

private fun readTile(bytes: ByteArray): Bitmap {
    val options = BitmapFactory.Options().apply { inScaled = false }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: throw IOException("Unreadable map tile")
}
