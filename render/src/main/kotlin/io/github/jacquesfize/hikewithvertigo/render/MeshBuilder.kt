package io.github.jacquesfize.hikewithvertigo.render

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** Collects coloured triangles. Colours are numbers in a palette given when drawing. */
internal class MeshBuilder(private val origin: Vec3 = Vec3(0.0, 0.0, 0.0)) {
    /** Per vertex: position, normal, colour. */
    private var vertices = DoubleArray(700)
    private var indices = IntArray(600)
    var count = 0
        private set
    private var used = 0

    fun vertex(p: Vec3, normal: Vec3, color: Int): Int {
        val i = count * 7
        if (i + 7 > vertices.size) vertices = vertices.copyOf(vertices.size * 2)
        doubleArrayOf(p.x, p.y, p.z, normal.x, normal.y, normal.z, color.toDouble()).copyInto(vertices, i)
        return count++
    }
    fun position(i: Int) = Vec3(vertices[i * 7], vertices[i * 7 + 1], vertices[i * 7 + 2])

    fun triangle(a: Int, b: Int, c: Int) {
        if (used + 3 > indices.size) indices = indices.copyOf(indices.size * 2)
        indices[used++] = a
        indices[used++] = b
        indices[used++] = c
    }

    /** Adds another mesh, each of its points and normals moved to its place. */
    fun add(other: MeshBuilder, point: (Vec3) -> Vec3, normal: (Vec3) -> Vec3) {
        val first = count
        for (i in 0 until other.count) {
            val v = other.vertices
            vertex(point(other.position(i)), normal(Vec3(v[i * 7 + 3], v[i * 7 + 4], v[i * 7 + 5])).normalized(), v[i * 7 + 6].toInt())
        }
        for (k in 0 until other.used step 3) triangle(first + other.indices[k], first + other.indices[k + 1], first + other.indices[k + 2])
    }

    fun box(size: Vec3, at: Vec3, color: Int) {
        val axes = listOf(Vec3(1.0, 0.0, 0.0), Vec3(0.0, 1.0, 0.0), Vec3(0.0, 0.0, 1.0))
        val halves = listOf(size.x / 2, size.y / 2, size.z / 2)
        for (a in 0..2) for (side in listOf(1.0, -1.0)) {
            val normal = axes[a] * side
            val u = axes[(a + 1) % 3] * halves[(a + 1) % 3]
            val v = axes[(a + 2) % 3] * halves[(a + 2) % 3]
            val middle = at + normal * halves[a]
            val (p, q, r, s) = listOf(middle - u - v, middle + u - v, middle + u + v, middle - u + v).map { vertex(it, normal, color) }
            triangle(p, q, r)
            triangle(p, r, s)
        }
    }

    fun bar(from: Vec3, to: Vec3, radius: Double, color: Int) {
        tube(listOf(from, to), radius, 8, color)
        // Closed ends: posts are seen from above
        val along = (to - from).normalized()
        for ((end, normal) in listOf(from to along * -1.0, to to along)) {
            val middle = vertex(end, normal, color)
            val ring = ring(along, 8).map { vertex(end + it * radius, normal, color) }
            for (k in ring.indices) triangle(middle, ring[k], ring[(k + 1) % ring.size])
        }
    }

    /** Smooth line through the points. */
    fun rope(points: List<Vec3>, radius: Double, color: Int) {
        // Up to the next bend it needs no more pieces than this
        val pieces = max(24, points.size - 1)
        tube((0..pieces).map { curve(points, it.toDouble() / pieces * (points.size - 1)) }, radius, 6, color)
    }

    private fun tube(line: List<Vec3>, radius: Double, sides: Int, color: Int) {
        val rings = line.indices.map { i ->
            val along = (line[minOf(i + 1, line.size - 1)] - line[max(i - 1, 0)]).normalized()
            ring(along, sides).map { vertex(line[i] + it * radius, it, color) }
        }
        for ((a, b) in rings.zipWithNext()) for (k in 0 until sides) {
            val next = (k + 1) % sides
            triangle(a[k], a[next], b[k])
            triangle(b[k], a[next], b[next])
        }
    }

    /** Unit vectors all around a direction. */
    private fun ring(along: Vec3, sides: Int): List<Vec3> {
        val across = (along cross if (along.z * along.z < 0.8) Vec3(0.0, 0.0, 1.0) else Vec3(1.0, 0.0, 0.0)).normalized()
        val other = along cross across
        return List(sides) { k -> (2 * PI * k / sides).let { across * cos(it) + other * sin(it) } }
    }

    /** Catmull-Rom curve: passes through every point. */
    private fun curve(p: List<Vec3>, at: Double): Vec3 {
        val i = at.toInt().coerceIn(0, p.size - 2)
        val t = at - i
        val a = p[i]
        val b = p[i + 1]
        val before = p.getOrNull(i - 1) ?: (a * 2.0 - b)
        val after = p.getOrNull(i + 2) ?: (b * 2.0 - a)
        return (a * 2.0 + (b - before) * t + (before * 2.0 - a * 5.0 + b * 4.0 - after) * (t * t) + (a * 3.0 - before - b * 3.0 + after) * (t * t * t)) * 0.5
    }

    fun build(): MeshData {
        val data = vertexBuffer(count)
        for (i in 0 until count * 7 step 7) {
            data.putFloat((vertices[i] - origin.x).toFloat()).putFloat((vertices[i + 1] - origin.y).toFloat()).putFloat((vertices[i + 2] - origin.z).toFloat())
            for (k in 3..5) data.putShort((vertices[i + k] * 32767).roundToInt().toShort())
            data.putShort(vertices[i + 6].toInt().toShort())
        }
        data.flip()
        return MeshData(data, indexBuffer(indices, used))
    }
}
