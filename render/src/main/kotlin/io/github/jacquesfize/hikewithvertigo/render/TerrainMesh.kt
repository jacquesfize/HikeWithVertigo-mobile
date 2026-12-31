package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.HeightAt
import io.github.jacquesfize.hikewithvertigo.core.HeightGrid
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.IntBuffer
import kotlin.math.floor
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Bilinear height; ignores unknown neighbours. NaN outside the grid or where the terrain is unknown. */
internal fun sampleHeight(grid: HeightGrid, x: Double, y: Double): Double {
    val b = grid.bounds
    if (!(x >= b.minX && x <= b.maxX && y >= b.minY && y <= b.maxY)) return Double.NaN
    val c = ((x - b.minX) / (b.maxX - b.minX) * grid.width - 0.5).coerceIn(0.0, grid.width - 1.0)
    val r = ((b.maxY - y) / (b.maxY - b.minY) * grid.height - 0.5).coerceIn(0.0, grid.height - 1.0)
    val c0 = floor(c).toInt()
    val r0 = floor(r).toInt()
    var sum = 0.0
    var weight = 0.0
    for (dr in 0..1) for (dc in 0..1) {
        val w = (if (dr == 1) r - r0 else 1 - r + r0) * (if (dc == 1) c - c0 else 1 - c + c0)
        if (w <= 0) continue
        val h = grid.data[(r0 + dr) * grid.width + c0 + dc]
        if (h.isNaN()) continue
        sum += w * h
        weight += w
    }
    return if (weight > 0) sum / weight else Double.NaN
}

/**
 * Triangles ready for the graphics card. Positions are metres around the middle of the area, heights are real.
 * Kept in memory after the upload, to draw again if Android takes the graphics context away.
 */
internal class MeshData(
    /** Per vertex: x, height, z as floats, then the normal as 3 shorts, and one for the colour number of a [MeshBuilder]. */
    val vertices: ByteBuffer,
    val indices: IntBuffer,
    /** The same triangles by place, to draw only those in view. Empty for a mesh always drawn whole. */
    val parts: List<MeshPart> = emptyList(),
) {
    companion object { const val STRIDE = 20 }
}

/** Triangles standing together, in the box from [low] to [high], metres around the middle of the mesh. */
internal class MeshPart(val first: Int, val count: Int, val low: Vec3, val high: Vec3)

/** Cells per side of a part. Smaller ones leave out more of what is not seen, but each is one more order to the graphics card. */
private const val PART = 48

/**
 * The parts of a mesh around [origin] that the camera may see, closest first: what they hide is then never coloured.
 * At eye level that is a small share of the ground, and all of it would be too much for a phone at each frame.
 */
internal fun Camera.sees(parts: List<MeshPart>, origin: Vec3): List<MeshPart> {
    val from = position - origin
    val slopeX = tan * aspect
    // The panels shift the picture: its borders are not at the same angle on both sides
    val leftward = (1 - 2 * offsetX / width) * slopeX
    val rightward = (1 + 2 * offsetX / width) * slopeX
    val below = (1 + 2 * offsetY / height) * tan
    val above = (1 - 2 * offsetY / height) * tan
    val ahead = back * -1.0
    // Everything seen is on the positive side of each
    val sides = listOf(right + ahead * leftward, ahead * rightward - right, up + ahead * below, ahead * above - up, ahead)
    return parts.mapNotNull { part ->
        val middle = (part.low + part.high) * 0.5 - from
        val half = (part.high - part.low) * 0.5
        val seen = sides.all { n -> (middle dot n) + abs(half.x * n.x) + abs(half.y * n.y) + abs(half.z * n.z) >= 0 }
        if (seen) part to middle.length else null
    }.sortedBy { it.second }.map { it.first }
}

internal class TerrainMesh(
    val bounds: Bounds, val origin: Vec3, val minHeight: Float, val maxHeight: Float,
    val ground: MeshData,
    /** Vertical walls closing the block. */
    val wall: MeshData?,
)

/**
 * [around] is a finer terrain laid over this one: its area is left empty, and the cells at its border pass just below it.
 * That is for a fixed area; one that changes is cut out when drawing.
 */
internal fun buildTerrain(grid: HeightGrid, skirt: Boolean = false, around: HeightGrid? = null): TerrainMesh {
    val b = grid.bounds
    val w = grid.width
    val h = grid.height
    val data = grid.data
    val sizeX = b.maxX - b.minX
    val sizeY = b.maxY - b.minY
    val cellX = sizeX / w
    val cellY = sizeY / h
    var low = Float.POSITIVE_INFINITY
    var high = Float.NEGATIVE_INFINITY
    for (v in data) {
        if (v < low) low = v
        if (v > high) high = v
    }
    require(low <= high) { "no terrain data" }

    val origin = Vec3((b.minX + b.maxX) / 2, 0.0, -(b.minY + b.maxY) / 2)
    val heights = FloatArray(w * h)
    val vertices = vertexBuffer(w * h)
    fun localX(c: Int) = ((c + 0.5) * cellX - sizeX / 2).toFloat()
    fun localZ(r: Int) = ((r + 0.5) * cellY - sizeY / 2).toFloat()

    /** Slope between two neighbours, falling back to the centre where one is unknown. */
    fun slope(before: Float, here: Float, after: Float, cell: Double): Double {
        val steps = (if (before.isNaN()) 0 else 1) + (if (after.isNaN()) 0 else 1)
        if (steps == 0) return 0.0
        return ((if (after.isNaN()) here else after) - (if (before.isNaN()) here else before)) / (steps * cell)
    }

    for (r in 0 until h) for (c in 0 until w) {
        val i = r * w + c
        val v = data[i]
        val known = !v.isNaN()
        var height = if (known) v else low
        if (around != null) {
            // Overlapping cells pass just below the detailed ground instead of poking through it
            val inner = sampleHeight(around, b.minX + (c + 0.5) * cellX, b.maxY - (r + 0.5) * cellY)
            if (!inner.isNaN()) height = min(height, inner.toFloat()) - 3
        }
        heights[i] = height
        var nx = 0.0
        var nz = 0.0
        if (known) {
            nx = -slope(if (c > 0) data[i - 1] else Float.NaN, v, if (c < w - 1) data[i + 1] else Float.NaN, cellX)
            nz = -slope(if (r > 0) data[i - w] else Float.NaN, v, if (r < h - 1) data[i + w] else Float.NaN, cellY)
        }
        val k = 1 / sqrt(nx * nx + 1 + nz * nz)
        vertices.vertex(localX(c), height, localZ(r), nx * k, k, nz * k)
    }

    val covered = around?.bounds
    // Written once, where it stays: a list and its copy together are too much for the memory of a small phone
    val indices = indexBuffer((w - 1) * (h - 1) * 6)
    val parts = mutableListOf<MeshPart>()
    for (top in 0 until h - 1 step PART) for (left in 0 until w - 1 step PART) {
        val first = indices.position()
        var floor = Float.POSITIVE_INFINITY
        var ceiling = Float.NEGATIVE_INFINITY
        val lastRow = min(top + PART, h - 1)
        val lastColumn = min(left + PART, w - 1)
        for (r in top until lastRow) for (c in left until lastColumn) {
            val a = r * w + c
            if (covered != null) {
                // Whole cells inside the covered area are skipped; those on its edge stay and overlap a little
                val x = b.minX + (c + 0.5) * cellX
                val y = b.maxY - (r + 0.5) * cellY
                if (x > covered.minX && x + cellX < covered.maxX && y < covered.maxY && y - cellY > covered.minY) continue
            }
            val d = a + w
            if (data[a + 1].isNaN() || data[d].isNaN()) continue
            if (!data[a].isNaN()) {
                indices.put(a).put(d).put(a + 1)
            }
            if (!data[d + 1].isNaN()) {
                indices.put(a + 1).put(d).put(d + 1)
            }
        }
        for (r in top..lastRow) for (c in left..lastColumn) {
            floor = min(floor, heights[r * w + c])
            ceiling = max(ceiling, heights[r * w + c])
        }
        val count = indices.position() - first
        if (count > 0) parts += MeshPart(
            first, count, Vec3(localX(left).toDouble(), floor.toDouble(), localZ(top).toDouble()),
            Vec3(localX(lastColumn).toDouble(), ceiling.toDouble(), localZ(lastRow).toDouble()),
        )
    }
    vertices.flip()
    indices.flip()
    val wall = if (skirt) buildWall(grid, heights, low - max(sizeX, sizeY).toFloat() * 0.03f, ::localX, ::localZ) else null
    return TerrainMesh(b, origin, low, high, MeshData(vertices, indices, parts), wall)
}

/** Closes the four sides so the terrain reads as a cut block. The x of a normal says how far down a vertex is, 0-1. */
private fun buildWall(grid: HeightGrid, top: FloatArray, base: Float, localX: (Int) -> Float, localZ: (Int) -> Float): MeshData {
    val w = grid.width
    val h = grid.height
    val ring = buildList {
        for (c in 0 until w - 1) add(c)
        for (r in 0 until h - 1) add(r * w + w - 1)
        for (c in w - 1 downTo 1) add((h - 1) * w + c)
        for (r in h - 1 downTo 1) add(r * w)
    }
    val vertices = vertexBuffer(ring.size * 2)
    val indices = IntArray(ring.size * 6)
    var n = 0
    ring.forEachIndexed { k, i ->
        vertices.vertex(localX(i % w), top[i], localZ(i / w), 0.0, 0.0, 0.0)
        vertices.vertex(localX(i % w), base, localZ(i / w), 1.0, 0.0, 0.0)
        val next = (k + 1) % ring.size
        if (!grid.data[i].isNaN() && !grid.data[ring[next]].isNaN()) {
            for (v in intArrayOf(k * 2, k * 2 + 1, next * 2, next * 2, k * 2 + 1, next * 2 + 1)) indices[n++] = v
        }
    }
    vertices.flip()
    return MeshData(vertices, indexBuffer(indices, n))
}

internal fun vertexBuffer(count: Int): ByteBuffer = ByteBuffer.allocateDirect(count * MeshData.STRIDE).order(ByteOrder.nativeOrder())

private fun ByteBuffer.vertex(x: Float, y: Float, z: Float, nx: Double, ny: Double, nz: Double) {
    putFloat(x).putFloat(y).putFloat(z)
    putShort((nx * 32767).toInt().toShort()).putShort((ny * 32767).toInt().toShort()).putShort((nz * 32767).toInt().toShort()).putShort(0)
}

private fun indexBuffer(count: Int): IntBuffer = ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder()).asIntBuffer()

internal fun indexBuffer(indices: IntArray, count: Int): IntBuffer = indexBuffer(count).apply { put(indices, 0, count).flip() }
