package io.github.jacquesfize.hikewithvertigo.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Real cell of the older IGN model, metres. */
private const val RGE_CELL = 5.0
private const val TILE = 256
private const val WORLD = 2 * PI * 6378137
private const val MAX_ZOOM = 15
private const val MIN_ZOOM = 9
/** Most cells handled at once, whatever the caller asks. */
private const val MAX_CELLS = 4096.0 * 4096.0

/**
 * Every IGN request is one block of the world lattice, this many cells per side. Coarse
 * cells get smaller blocks, or they would reach tens of kilometres beyond the trail.
 */
private fun blockCells(cell: Double) = if (cell >= 8) 128 else if (cell >= 4) 256 else 512

/** Both services mark unknown ground with impossible heights. */
private fun clean(h: Float) = if (h > -1000 && h < 9000) h else Float.NaN

/** Little-endian 32-bit floats, as IGN sends them. */
fun decodeBil(bytes: ByteArray, cells: Int): FloatArray {
    check(bytes.size == cells * 4) { "Unexpected IGN answer" }
    return FloatArray(cells) { i ->
        fun byte(k: Int) = (bytes[i * 4 + k].toInt() and 0xFF) shl (8 * k)
        clean(Float.fromBits(byte(0) or byte(1) or byte(2) or byte(3)))
    }
}

/** From the ARGB pixels of a tile. They must not have been colour corrected, which would change the heights. */
fun decodeTerrarium(argb: IntArray): FloatArray = FloatArray(argb.size) { i ->
    val p = argb[i]
    if (p ushr 24 == 0) Float.NaN
    else clean((((p shr 16) and 0xFF) * 256.0 + ((p shr 8) and 0xFF) + (p and 0xFF) / 256.0 - 32768).toFloat())
}

/** Number of the block holding a cell, row by row; the same at any resolution. */
private fun blockIndex(x: Int, y: Int, width: Int, block: Int) = y / block * ((width + block - 1) / block) + x / block

/** Unknown where IGN has no data, a block failed or was not among those asked for. */
private suspend fun ignHeights(
    source: HeightSource, model: IgnModel, m: Bounds, width: Int, height: Int, block: Int, only: Set<Int>? = null,
): FloatArray {
    val out = FloatArray(width * height) { Float.NaN }
    val cx = (m.maxX - m.minX) / width
    val cy = (m.maxY - m.minY) / height
    coroutineScope {
        for (y in 0..<height step block) for (x in 0..<width step block) {
            if (only != null && blockIndex(x, y, width, block) !in only) continue
            val w = min(block, width - x)
            val h = min(block, height - y)
            val box = Bounds(minX = m.minX + x * cx, maxX = m.minX + (x + w) * cx, maxY = m.maxY - y * cy, minY = m.maxY - (y + h) * cy)
            launch {
                val data = try {
                    source.ignBlock(model, box, w, h)
                } catch (_: Exception) {
                    // Cancelled ourselves, unlike a request that timed out: stop here
                    ensureActive()
                    return@launch
                }
                for (row in 0..<h) data.copyInto(out, (y + row) * width + x, row * w, (row + 1) * w)
            }
        }
    }
    return out
}

private suspend fun terrariumHeights(source: HeightSource, m: Bounds, width: Int, height: Int): FloatArray {
    val cell = (m.maxX - m.minX) / width
    val zoom = min(MAX_ZOOM, max(MIN_ZOOM, ceil(log2(WORLD / TILE / cell) - 0.3).toInt()))
    val size = WORLD / TILE / (1 shl zoom)
    // Whole pixels around the area, plus one for interpolation
    val px0 = floor((m.minX + WORLD / 2) / size).toInt() - 1
    val py0 = floor((WORLD / 2 - m.maxY) / size).toInt() - 1
    val px1 = ceil((m.maxX + WORLD / 2) / size).toInt() + 1
    val py1 = ceil((WORLD / 2 - m.minY) / size).toInt() + 1
    val w = px1 - px0 + 1
    val h = py1 - py0 + 1
    check(w.toDouble() * h <= MAX_CELLS) { "Area too large" }
    val mosaic = FloatArray(w * h) { Float.NaN }

    suspend fun fill(tx: Int, ty: Int) {
        var tile: FloatArray? = null
        var up = 0
        // Fine tiles are missing in places: use the coarser one above
        while (zoom - up >= MIN_ZOOM) {
            tile = source.terrariumTile(zoom - up, tx shr up, ty shr up)
            if (tile != null) break
            up++
        }
        if (tile == null) return
        for (y in max(py0, ty * TILE)..min(py1, ty * TILE + TILE - 1)) {
            for (x in max(px0, tx * TILE)..min(px1, tx * TILE + TILE - 1)) {
                mosaic[(y - py0) * w + x - px0] = tile[((y shr up) and (TILE - 1)) * TILE + ((x shr up) and (TILE - 1))]
            }
        }
    }
    val failures = coroutineScope {
        val jobs = mutableListOf<Deferred<Exception?>>()
        for (ty in py0.floorDiv(TILE)..py1.floorDiv(TILE)) for (tx in px0.floorDiv(TILE)..px1.floorDiv(TILE)) {
            jobs += async {
                try {
                    fill(tx, ty)
                    null
                } catch (e: Exception) {
                    ensureActive()
                    e
                }
            }
        }
        jobs.awaitAll()
    }
    if (failures.all { it != null }) {
        val first = failures.first()!!
        // A request that timed out must not look like our own cancellation, which callers ignore
        throw if (first is CancellationException) IllegalStateException("World terrain did not answer", first) else first
    }

    val out = FloatArray(width * height)
    for (row in 0..<height) {
        val fy = (WORLD / 2 - (m.maxY - ((row + 0.5) * (m.maxY - m.minY)) / height)) / size - 0.5 - py0
        val y0 = floor(fy).toInt()
        val ty = fy - y0
        for (col in 0..<width) {
            val fx = (m.minX + (col + 0.5) * cell + WORLD / 2) / size - 0.5 - px0
            val x0 = floor(fx).toInt()
            out[row * width + col] = bilinear(mosaic, w, x0, y0, x0 + 1, y0 + 1, fx - x0, ty)
        }
    }
    return out
}

/** Unknown as soon as one of the four cells is. */
private fun bilinear(data: FloatArray, width: Int, x0: Int, y0: Int, x1: Int, y1: Int, tx: Double, ty: Double): Float {
    fun at(x: Int, y: Int) = data[y * width + x].toDouble()
    return ((at(x0, y0) * (1 - tx) + at(x1, y0) * tx) * (1 - ty) + (at(x0, y1) * (1 - tx) + at(x1, y1) * tx) * ty).toFloat()
}

/** Spreads known values into unknown cells, smoothly, by averaging at ever coarser scales. */
private fun spread(data: FloatArray, width: Int, height: Int): FloatArray {
    if (width <= 1 && height <= 1) return data
    val w = (width + 1) / 2
    val h = (height + 1) / 2
    val sum = FloatArray(w * h)
    val count = IntArray(w * h)
    for (y in 0..<height) for (x in 0..<width) {
        val v = data[y * width + x]
        if (v.isNaN()) continue
        val i = (y shr 1) * w + (x shr 1)
        sum[i] += v
        count[i]++
    }
    val coarse = spread(FloatArray(w * h) { if (count[it] > 0) sum[it] / count[it] else Float.NaN }, w, h)
    return FloatArray(data.size) { i ->
        if (!data[i].isNaN()) return@FloatArray data[i]
        val cx = min(w - 1.0, max(0.0, (i % width - 0.5) / 2))
        val cy = min(h - 1.0, max(0.0, (i / width - 0.5) / 2))
        val x0 = cx.toInt()
        val y0 = cy.toInt()
        bilinear(coarse, w, x0, y0, min(w - 1, x0 + 1), min(h - 1, y0 + 1), cx - x0, cy - y0)
    }
}

/**
 * Fills IGN's unknown cells with world terrain. The two models differ by several metres,
 * which would draw a false cliff along the border, so the difference is blended in.
 */
fun patchHeights(ign: FloatArray, world: FloatArray, width: Int, height: Int): FloatArray {
    val gap = spread(FloatArray(ign.size) { ign[it] - world[it] }, width, height)
    return FloatArray(ign.size) { i -> if (ign[i].isNaN()) world[i] + (if (gap[i].isNaN()) 0f else gap[i]) else ign[i] }
}

/**
 * RGE repeats its nearest value in finer cells, which turns slopes into stairs and makes
 * them look steeper. A tent filter as wide as the real cell restores the slope.
 */
fun removeSteps(data: FloatArray, width: Int, height: Int, cell: Double): FloatArray {
    if (cell >= 2 * RGE_CELL) return data
    // Close to the real cell size, repeats fall irregularly and need a wider filter
    val reach = if (cell > 3) 2.6 * cell else RGE_CELL
    val weights = generateSequence(0) { it + 1 }.takeWhile { it * cell < reach }.map { 1 - (it * cell) / reach }.toList().toDoubleArray()
    fun pass(from: FloatArray, step: Int, size: Int) = FloatArray(from.size) { i ->
        if (from[i].isNaN()) return@FloatArray Float.NaN
        val place = i / step % size
        var sum = 0.0
        var total = 0.0
        for (k in max(1 - weights.size, -place)..min(weights.size - 1, size - 1 - place)) {
            val v = from[i + k * step].toDouble()
            if (v.isNaN()) continue
            val weight = weights[abs(k)]
            sum += v * weight
            total += weight
        }
        (sum / total).toFloat()
    }
    return pass(pass(data, 1, width), width, height)
}

/** LiDAR blends "no data" into its border cells, so those bordering unknown ground go too. */
fun trimBorder(data: FloatArray, width: Int, height: Int): FloatArray = FloatArray(data.size) { i ->
    val x = i % width
    val y = i / width
    for (r in max(0, y - 1)..min(height - 1, y + 1)) {
        for (c in max(0, x - 1)..min(width - 1, x + 1)) if (data[r * width + c].isNaN()) return@FloatArray Float.NaN
    }
    data[i]
}

/** Averages blocks of k x k cells. [width] and [height] are those of the result. */
fun shrink(data: FloatArray, width: Int, height: Int, k: Int): FloatArray = FloatArray(width * height) { i ->
    val x = i % width * k
    val y = i / width * k
    var sum = 0.0
    var count = 0
    for (r in y..<y + k) for (c in x..<x + k) {
        val v = data[r * width * k + c]
        if (v.isNaN()) continue
        sum += v.toDouble()
        count++
    }
    if (count > 0) (sum / count).toFloat() else Float.NaN
}

private fun countMissing(data: FloatArray) = data.count { it.isNaN() }

/** LiDAR first, then the older IGN model, only for the blocks where LiDAR has gaps. */
private suspend fun franceHeights(source: HeightSource, m: Bounds, width: Int, height: Int, cell: Double, block: Int): FloatArray {
    val raw = ignHeights(source, IgnModel.LIDAR, m, width, height, block)
    val missing = countMissing(raw)
    if (missing == 0) return raw
    val lidar = if (missing < raw.size) trimBorder(raw, width, height) else null
    val gaps = lidar?.let {
        val found = mutableSetOf<Int>()
        for (i in it.indices) if (it[i].isNaN()) found += blockIndex(i % width, i / width, width, block)
        found
    }
    // Asked for coarse cells, RGE is wrong by up to 300 m near cliffs: ask finer and average
    val k = min(4, max(1, ceil(cell / RGE_CELL).toInt()))
    val fine = ignHeights(source, IgnModel.RGE, m, width * k, height * k, block * k, gaps)
    val smooth = removeSteps(fine, width * k, height * k, cell / k)
    val older = if (k == 1) smooth else shrink(smooth, width, height, k)
    return if (lidar != null) patchHeights(lidar, older, width, height) else older
}

/** Nearest of 1, 1.5, 2, 3, 4, 6, 8... Mercator metres, so that block sizes do not depend on the trail. */
fun latticeCell(wanted: Double): Double {
    val power = 2.0.pow(floor(log2(wanted)))
    // The first of equals wins
    return listOf(power, 1.5 * power, 2 * power).minBy { abs(ln(it / wanted)) }
}

/** Whole blocks of the world lattice around some bounds. [west] and [north]: cells from the origin of the world map. */
internal class Lattice(val cell: Double, val block: Int, val west: Int, val north: Int, val width: Int, val height: Int) {
    val area get() = Bounds(minX = west * cell, maxX = (west + width) * cell, maxY = north * cell, minY = (north - height) * cell)
}

/** [cell] must come from [latticeCell]. */
internal fun latticeAround(m: Bounds, cell: Double): Lattice {
    val block = blockCells(cell)
    val blockSize = block * cell
    val left = floor(m.minX / blockSize)
    val top = ceil(m.maxY / blockSize)
    val across = ceil(m.maxX / blockSize) - left
    val down = top - floor(m.minY / blockSize)
    // Checked before turning into whole numbers, which would hide NaN and overflows
    check(across * block * down * block <= MAX_CELLS) { "Area too large" }
    return Lattice(cell, block, left.toInt() * block, top.toInt() * block, across.toInt() * block, down.toInt() * block)
}

/**
 * Terrain covering at least the bounds, on a fixed world lattice. Only whole blocks are
 * requested (see blockCells, about 700 m for the analysis): boxes cropped around the trail
 * would tell the map service where it starts and goes.
 */
suspend fun loadLattice(source: HeightSource, bounds: Bounds, origin: LonLat, cellSize: Double): HeightGrid = withContext(Dispatchers.Default) {
    val k = localScale(origin)
    val m = toMercatorBounds(bounds, origin)
    val cell = latticeCell(cellSize / k)
    val lattice = latticeAround(m, cell)
    val (block, west, north) = Triple(lattice.block, lattice.west, lattice.north)
    val (width, height) = lattice.width to lattice.height
    val area = lattice.area

    val ign = franceHeights(source, area, width, height, cell * k, block)
    ensureActive()
    val missing = countMissing(ign)
    val data = if (missing == 0) ign else try {
        val world = terrariumHeights(source, area, width, height)
        if (missing == ign.size) world else patchHeights(ign, world, width, height)
    } catch (e: Exception) {
        ensureActive()
        // Part of the area is still known: keep it
        if (missing == ign.size) throw e
        ign
    }

    // Crop to the bounds, plus one cell for interpolation
    val x0 = max(0, floor(m.minX / cell).toInt() - west - 1)
    val x1 = min(width, ceil(m.maxX / cell).toInt() - west + 1)
    val y0 = max(0, north - ceil(m.maxY / cell).toInt() - 1)
    val y1 = min(height, north - floor(m.minY / cell).toInt() + 1)
    val w = x1 - x0
    val h = y1 - y0
    val out = FloatArray(w * h)
    var patched = 0
    for (y in 0..<h) {
        val from = (y0 + y) * width + x0
        data.copyInto(out, y * w, from, from + w)
        for (x in 0..<w) if (ign[from + x].isNaN()) patched++
    }
    check(!out.all { it.isNaN() }) { "No terrain here" }
    val share = patched.toDouble() / out.size
    val ox = mercatorX(origin.lon)
    val oy = mercatorY(origin.lat)
    HeightGrid(
        bounds = Bounds(
            minX = ((west + x0) * cell - ox) * k, maxX = ((west + x1) * cell - ox) * k,
            maxY = ((north - y0) * cell - oy) * k, minY = ((north - y1) * cell - oy) * k,
        ),
        width = w, height = h, data = out, source = if (share > 0.5) TerrainSource.TERRARIUM else TerrainSource.IGN, patched = share,
    )
}

/** Same terrain, resampled to exactly the bounds asked for. */
suspend fun loadGrid(source: HeightSource, bounds: Bounds, origin: LonLat, cellSize: Double): HeightGrid = withContext(Dispatchers.Default) {
    val spanX = bounds.maxX - bounds.minX
    val spanY = bounds.maxY - bounds.minY
    check(spanX / cellSize * (spanY / cellSize) <= MAX_CELLS) { "Area too large" }
    val width = max(1, (spanX / cellSize).roundToInt())
    val height = max(1, (spanY / cellSize).roundToInt())
    val lattice = loadLattice(source, bounds, origin, cellSize)
    val at = gridSampler(lattice)
    val data = FloatArray(width * height) { i ->
        at.at(bounds.minX + ((i % width + 0.5) / width) * spanX, bounds.maxY - ((i / width + 0.5) / height) * spanY).toFloat()
    }
    HeightGrid(bounds, width, height, data, lattice.source, lattice.patched)
}
