package io.github.jacquesfize.hikewithvertigo.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/*
 * Trees, bushes and rocks to stand on the terrain. IGN tells what covers the ground (CoSIA) and how high it rises above
 * it (LiDAR HD). Neither is enough: heights alone take cliffs for trees 100 m high.
 */

private const val WORLD = 2 * PI * 6378137
private const val TILE = 256

/** Only what changes the scenery; the rest is [OTHER]. */
enum class Cover { OTHER, CONIFER, BROADLEAF, SHRUB, BARE }

/** The whole legend of CoSIA. All its colours are needed, or a roof would pass for the closest of the others. */
private val LEGEND = listOf(
    0x126421 to Cover.CONIFER, 0x4C9129 to Cover.BROADLEAF, 0xB5C335 to Cover.SHRUB, 0xBBB096 to Cover.BARE,
) + listOf(
    0x8CD76A, 0xCE7079, 0x3375A1, 0x222222, 0xDF8B52, 0xD0A349, 0xB9E2D4, 0xA6AAB7, 0x987752, 0x62D0FF, 0xDECF55, 0xB08290, 0xE9EFFE,
).map { it to Cover.OTHER }
/** Squared distance between colours. Published ones vary by 2 or so; those halfway between two areas belong to none. */
private const val TOLERANCE = 3 * 12 * 12

fun coverOf(argb: Int): Cover {
    if (argb ushr 24 < 128) return Cover.OTHER
    var best = Cover.OTHER
    var closest = TOLERANCE
    for ((colour, cover) in LEGEND) {
        fun gap(shift: Int) = ((argb shr shift) and 0xFF) - ((colour shr shift) and 0xFF)
        val d = gap(16) * gap(16) + gap(8) * gap(8) + gap(0) * gap(0)
        if (d <= closest) {
            closest = d
            best = cover
        }
    }
    return best
}

enum class PlantKind { CONIFER, BROADLEAF, SHRUB, ROCK }

/** Something standing on the ground, in local metres. [turn]: radians. */
class Plant(val kind: PlantKind, val x: Double, val y: Double, val height: Float, val width: Float, val turn: Float)

/** Standard tiles over an area, first and last included. */
private fun coverTiles(m: Bounds): List<Pair<Int, Int>> {
    val size = WORLD / (1 shl Plants.COVER_ZOOM)
    fun range(low: Double, high: Double) = floor((low + WORLD / 2) / size).toInt()..floor((high + WORLD / 2) / size).toInt()
    // Rows go south
    return range(-m.maxY, -m.minY).flatMap { y -> range(m.minX, m.maxX).map { x -> x to y } }
}

private fun plantLattice(m: Bounds, origin: LonLat) = latticeAround(m, latticeCell(Plants.CELL / localScale(origin)))

/** The blocks of the lattice, each with its first column and row. */
private suspend fun <T> Lattice.eachBlock(work: suspend (west: Int, north: Int, area: Bounds) -> T): List<T> = coroutineScope {
    (0..<height step block).flatMap { row -> (0..<width step block).map { column -> west + column to north - row } }.map { (w, n) ->
        async { work(w, n, Bounds(minX = w * cell, maxX = (w + block) * cell, maxY = n * cell, minY = (n - block) * cell)) }
    }.awaitAll()
}

/** Asks for everything [loadPlants] needs, for offline use. [tile] asks for one tile of the ground cover. Failures are the caller's business. */
suspend fun fetchPlants(heights: HeightSource, bounds: Bounds, origin: LonLat, tile: suspend (z: Int, x: Int, y: Int) -> Unit): Unit = coroutineScope {
    val m = toMercatorBounds(bounds, origin)
    for ((x, y) in coverTiles(m)) async { tile(Plants.COVER_ZOOM, x, y) }
    plantLattice(m, origin).run { eachBlock { _, _, area -> heights.ignBlock(IgnModel.CANOPY, area, block, block) } }
}

/**
 * What stands inside the bounds. As for the terrain, only whole blocks and standard tiles are asked for. The same place
 * always gets the same trees, whatever the bounds: nothing jumps when one area replaces another.
 * [woods]: a wider area around the bounds, where only trees are wanted.
 */
suspend fun loadPlants(
    heights: HeightSource, cover: CoverSource, bounds: Bounds, origin: LonLat, trail: List<TrackSample>,
    most: Int = Plants.MOST, woods: Bounds = bounds,
): List<Plant> = withContext(Dispatchers.Default) {
    val m = toMercatorBounds(woods, origin)
    val close = toMercatorBounds(bounds, origin)
    val tiles = coroutineScope {
        coverTiles(m).map { (x, y) -> async { (x to y) to cover.coverTile(Plants.COVER_ZOOM, x, y) } }.awaitAll()
    }.toMap()
    // Nothing known here: outside France, or without network a hike saved by an older version
    if (tiles.values.all { it == null }) return@withContext emptyList()
    val pixel = WORLD / TILE / (1 shl Plants.COVER_ZOOM)
    fun coverAt(x: Double, y: Double): Cover {
        val px = floor((x + WORLD / 2) / pixel).toInt()
        val py = floor((WORLD / 2 - y) / pixel).toInt()
        val tile = tiles[px / TILE to py / TILE] ?: return Cover.OTHER
        return Cover.entries[tile[py % TILE * TILE + px % TILE].toInt()]
    }

    val lattice = plantLattice(m, origin)
    val found = lattice.eachBlock { west, north, area ->
        val block = PlantBlock(lattice.cell, lattice.block, west, north, localScale(origin), ::coverAt)
        // Most high mountain has nothing to measure
        if (block.grows(m, close)) block.canopy = heights.ignBlock(IgnModel.CANOPY, area, lattice.block, lattice.block)
        block.place(m, close, origin)
    }.flatten()
    keepClear(found, trail, woods, most)
}

private class PlantBlock(
    private val cell: Double, private val size: Int, private val west: Int, private val north: Int, private val scale: Double,
    private val coverAt: (Double, Double) -> Cover,
) {
    var canopy: FloatArray? = null

    private fun x(column: Int) = (west + column + 0.5) * cell
    private fun y(row: Int) = (north - row - 0.5) * cell
    private fun cover(column: Int, row: Int) = coverAt(x(column), y(row))

    private fun columns(m: Bounds) = max(0, ceil(m.minX / cell - 0.5).toInt() - west)..<min(size, ceil(m.maxX / cell - 0.5).toInt() - west)
    private fun rows(m: Bounds) = max(0, north - ceil(m.maxY / cell - 0.5).toInt())..<min(size, north - ceil(m.minY / cell - 0.5).toInt())

    /** Away from [close], only trees are wanted. */
    private fun wanted(cover: Cover, column: Int, row: Int, close: Bounds) = cover != Cover.OTHER &&
        (cover in TREES || (x(column) in close.minX..close.maxX && y(row) in close.minY..close.maxY))

    fun grows(m: Bounds, close: Bounds) =
        rows(m).any { r -> columns(m).any { c -> cover(c, r).let { it != Cover.BARE && wanted(it, c, r, close) } } }

    /** A number from 0 to 1 that only depends on the place in the world. */
    private fun chance(column: Int, row: Int, salt: Int): Double {
        var h = (west + column) * 374761393 + (north - row) * 668265263 + salt * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        h = (h xor (h ushr 16)) * 374761393
        return ((h xor (h ushr 15)) and 0xFFFFFF) / 16777216.0
    }

    /** One place in [step] x [step] cells, not always the same one: rows would show. */
    private fun chosen(column: Int, row: Int, step: Int, share: Double): Boolean {
        val c = (west + column).floorDiv(step) * step - west
        val r = north - ((north - row).floorDiv(step) * step)
        if (chance(c, r, 1) >= share) return false
        return column == c + (chance(c, r, 2) * step).toInt() && row == r - (chance(c, r, 3) * step).toInt()
    }

    private fun canopyAt(column: Int, row: Int) = canopy?.get(row * size + column)?.toDouble() ?: Double.NaN

    /** True for the top of a crown: nothing higher within its reach. */
    private fun isTop(column: Int, row: Int, height: Double): Boolean {
        val reach = max(1, ((1.2 + 0.09 * height) / (cell * scale)).toInt())
        for (r in max(0, row - reach)..min(size - 1, row + reach)) for (c in max(0, column - reach)..min(size - 1, column + reach)) {
            val other = canopyAt(c, r)
            if (other !in Plants.TREE || other < height || (c == column && r == row)) continue
            // The first of equals
            if (other > height || r < row || (r == row && c < column)) return false
        }
        return true
    }

    private fun heightOf(cover: Cover, column: Int, row: Int): Double? {
        val high = canopyAt(column, row)
        fun around(middle: Double, spread: Double) = middle * (1 - spread + 2 * spread * chance(column, row, 4))
        return when (cover) {
            Cover.CONIFER, Cover.BROADLEAF ->
                if (!high.isNaN()) high.takeIf { it in Plants.TREE && isTop(column, row, it) }
                else around(if (cover == Cover.CONIFER) Plants.USUAL_CONIFER else Plants.USUAL_BROADLEAF, 0.3)
                    .takeIf { chosen(column, row, Plants.TREE_STEP, Plants.TREES) }
            Cover.SHRUB -> (if (high in 0.5..4.0) high else around(1.1, 0.4)).takeIf { chosen(column, row, Plants.SHRUB_STEP, Plants.SHRUBS) }
            Cover.BARE -> around(0.65, 0.6).takeIf { chosen(column, row, Plants.ROCK_STEP, Plants.ROCKS) }
            Cover.OTHER -> null
        }
    }

    fun place(m: Bounds, close: Bounds, origin: LonLat): List<Plant> = buildList {
        val ox = mercatorX(origin.lon)
        val oy = mercatorY(origin.lat)
        for (r in rows(m)) for (c in columns(m)) {
            val cover = cover(c, r)
            if (!wanted(cover, c, r, close)) continue
            val height = heightOf(cover, c, r) ?: continue
            val kind = when (cover) {
                Cover.CONIFER -> PlantKind.CONIFER
                Cover.BROADLEAF -> PlantKind.BROADLEAF
                Cover.SHRUB -> PlantKind.SHRUB
                else -> PlantKind.ROCK
            }
            val usual = when (kind) {
                PlantKind.CONIFER -> min(7.0, 0.8 + 0.28 * height)
                PlantKind.BROADLEAF -> min(10.0, 1.0 + 0.45 * height)
                PlantKind.SHRUB -> 1.5 * height
                PlantKind.ROCK -> 1.7 * height
            }
            add(Plant(
                kind, (x(c) + (chance(c, r, 5) - 0.5) * cell - ox) * scale, (y(r) + (chance(c, r, 6) - 0.5) * cell - oy) * scale,
                height.toFloat(), (usual * (0.85 + 0.3 * chance(c, r, 7))).toFloat(), (chance(c, r, 8) * 2 * PI).toFloat(),
            ))
        }
    }

    private companion object {
        val TREES = setOf(Cover.CONIFER, Cover.BROADLEAF)
    }
}

/** Leaves the trail in sight, and drops the farthest when there are too many. */
private fun keepClear(plants: List<Plant>, trail: List<TrackSample>, bounds: Bounds, most: Int): List<Plant> {
    val area = bounds.pad(4 * Analysis.STEP)
    fun near(s: TrackSample) = s.x in area.minX..area.maxX && s.y in area.minY..area.maxY
    val lines = trail.zipWithNext().filter { (a, b) -> a.segment == b.segment && (near(a) || near(b)) }
    fun away(p: Plant) = lines.minOfOrNull { (a, b) ->
        val dx = b.x - a.x
        val dy = b.y - a.y
        val l = dx * dx + dy * dy
        val t = if (l > 0) (((p.x - a.x) * dx + (p.y - a.y) * dy) / l).coerceIn(0.0, 1.0) else 0.0
        hypot(p.x - a.x - t * dx, p.y - a.y - t * dy)
    } ?: Double.POSITIVE_INFINITY
    val kept = plants.map { it to away(it) }.filter { (p, d) -> d >= max(Plants.CLEAR, Plants.CLEAR_LEAVES + p.width / 2) }
    return (if (kept.size > most) kept.sortedBy { it.second }.take(most) else kept).map { it.first }
}
