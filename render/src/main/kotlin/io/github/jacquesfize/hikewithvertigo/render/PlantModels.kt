package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.HeightAt
import io.github.jacquesfize.hikewithvertigo.core.Plant
import io.github.jacquesfize.hikewithvertigo.core.PlantKind
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** By number: trunk, conifer, broadleaf, bush, rock. */
internal val PLANT_COLORS = longArrayOf(0xFF6B4F3A, 0xFF2F5B3A, 0xFF5F8A3C, 0xFF8A9A45, 0xFFA9A396)
private const val TRUNK = 0

/** Side of the squares drawn or left out together, metres. */
private const val SQUARE = 64.0
/** Rocks do not hold on steeper ground: height over distance. */
private const val STEEPEST_ROCK = 0.9

/** Each shape is 1 high and 1 wide, and stands on the ground at the origin. The second one is for those far away. */
internal val PLANT_SHAPES: Map<PlantKind, Pair<MeshData, MeshData>> by lazy {
    fun shape(build: MeshBuilder.() -> Unit) = MeshBuilder().apply(build).build()
    mapOf(
        PlantKind.CONIFER to (shape {
            cone(-0.05, 0.3, 0.09, 4, TRUNK)
            cone(0.12, 0.58, 0.5, 7, 1)
            cone(0.36, 0.8, 0.37, 7, 1, turn = 0.4)
            cone(0.62, 1.0, 0.23, 7, 1)
        } to shape { cone(0.05, 1.0, 0.45, 5, 1) }),
        PlantKind.BROADLEAF to (shape {
            cone(-0.05, 0.6, 0.07, 4, TRUNK)
            blob(Vec3(0.06, 0.66, 0.0), Vec3(0.44, 0.34, 0.44), BALL, 2)
            blob(Vec3(-0.14, 0.46, 0.1), Vec3(0.34, 0.22, 0.34), BALL, 2)
        } to shape {
            cone(-0.05, 0.5, 0.07, 3, TRUNK)
            blob(Vec3(0.0, 0.6, 0.0), Vec3(0.5, 0.4, 0.5), BALL, 2)
        }),
        PlantKind.SHRUB to (shape { blob(Vec3(0.0, 0.4, 0.0), Vec3(0.5, 0.6, 0.5), BALL, 3) } to
            shape { blob(Vec3(0.0, 0.4, 0.0), Vec3(0.5, 0.6, 0.5), GEM, 3) }),
        PlantKind.ROCK to (shape { blob(Vec3(0.0, 0.3, 0.0), Vec3(0.5, 0.7, 0.4), BALL, 4) } to
            shape { blob(Vec3(0.0, 0.3, 0.0), Vec3(0.5, 0.7, 0.4), GEM, 4) }),
    )
}

/** One flat face: corners are not shared, so that the edges stay sharp. */
private fun MeshBuilder.face(a: Vec3, b: Vec3, c: Vec3, away: Vec3, color: Int) {
    val across = ((b - a) cross (c - a)).normalized()
    val normal = if ((across dot ((a + b + c) * (1.0 / 3) - away)) < 0) across * -1.0 else across
    triangle(vertex(a, normal, color), vertex(b, normal, color), vertex(c, normal, color))
}

private fun MeshBuilder.cone(from: Double, to: Double, radius: Double, sides: Int, color: Int, turn: Double = 0.0) {
    fun rim(k: Int) = (turn + 2 * PI * k / sides).let { Vec3(cos(it) * radius, from, sin(it) * radius) }
    val middle = Vec3(0.0, from, 0.0)
    for (k in 0 until sides) face(rim(k), rim(k + 1), Vec3(0.0, to, 0.0), middle, color)
}

private class Solid(val corners: List<Vec3>, val faces: List<List<Int>>)

private val GEM = Solid(
    listOf(Vec3(0.0, 1.0, 0.0), Vec3(1.0, 0.0, 0.0), Vec3(0.0, 0.0, 1.0), Vec3(-1.0, 0.0, 0.0), Vec3(0.0, 0.0, -1.0), Vec3(0.0, -1.0, 0.0)),
    (0..3).flatMap { listOf(listOf(0, 1 + it, 1 + (it + 1) % 4), listOf(5, 1 + it, 1 + (it + 1) % 4)) },
)

/** Twenty faces, a little uneven: a perfect one looks like a die. */
private val BALL = run {
    fun ring(y: Double, turn: Double) = List(5) { k -> (turn + 2 * PI * k / 5).let { Vec3(cos(it) * 0.894, y, sin(it) * 0.894) } }
    val even = listOf(Vec3(0.0, 1.0, 0.0)) + ring(0.447, 0.0) + ring(-0.447, PI / 5) + Vec3(0.0, -1.0, 0.0)
    Solid(even.mapIndexed { i, v -> v * (0.92 + 0.13 * sin(i * 2.4)) }, (0..4).flatMap {
        val next = (it + 1) % 5
        listOf(listOf(0, 1 + it, 1 + next), listOf(1 + it, 1 + next, 6 + it), listOf(6 + it, 6 + next, 1 + next), listOf(11, 6 + it, 6 + next))
    })
}

private fun MeshBuilder.blob(middle: Vec3, half: Vec3, solid: Solid, color: Int) {
    val corners = solid.corners.map { Vec3(middle.x + it.x * half.x, middle.y + it.y * half.y, middle.z + it.z * half.z) }
    for ((a, b, c) in solid.faces) face(corners[a], corners[b], corners[c], middle, color)
}

/** Plants standing on the ground, ready for the graphics card. Never changes. */
internal class PlantField(
    val origin: Vec3,
    /** For each: place around the origin, then height, width and turn, as floats. */
    val places: ByteBuffer,
    /** By kind and by square: which ones, and the box they fill. */
    val squares: Map<PlantKind, List<MeshPart>>,
) {
    val count get() = places.limit() / STRIDE
    companion object { const val STRIDE = 24 }
}

/** Null when nothing stands there. */
internal fun buildPlants(plants: List<Plant>, ground: HeightAt, origin: Vec3): PlantField? {
    val standing = plants.mapNotNull { p ->
        val foot = ground.at(p.x, p.y)
        val steep = p.kind == PlantKind.ROCK &&
            !(hypot(ground.at(p.x + 1, p.y) - ground.at(p.x - 1, p.y), ground.at(p.x, p.y + 1) - ground.at(p.x, p.y - 1)) / 2 < STEEPEST_ROCK)
        if (foot.isNaN() || steep) null else p to toWorld(p.x, p.y, foot) - origin
    }
    if (standing.isEmpty()) return null
    val places = ByteBuffer.allocateDirect(standing.size * PlantField.STRIDE).order(ByteOrder.nativeOrder())
    val squares = standing.groupBy { it.first.kind }.mapValues { (_, same) ->
        same.groupBy { (_, at) -> floor(at.x / SQUARE) to floor(at.z / SQUARE) }.values.map { square ->
            val first = places.position() / PlantField.STRIDE
            for ((p, at) in square) places.putFloat(at.x.toFloat()).putFloat(at.y.toFloat()).putFloat(at.z.toFloat()).putFloat(p.height).putFloat(p.width).putFloat(p.turn)
            val side = square.maxOf { it.first.width }.toDouble()
            MeshPart(
                first, square.size, Vec3(square.minOf { it.second.x } - side, square.minOf { it.second.y } - 1, square.minOf { it.second.z } - side),
                Vec3(square.maxOf { it.second.x } + side, square.maxOf { it.second.y + it.first.height }, square.maxOf { it.second.z } + side),
            )
        }
    }
    places.flip()
    return PlantField(origin, places, squares)
}

/** From this distance the overview starts to show plants, and from this share of it they have their full size, metres. */
private const val FIRST_SEEN = 580.0
private const val FULL = 0.6

/** Size of the plants on the overview, 0 to 1: they rise from the ground as the camera comes closer. */
internal fun plantGrowth(camera: Camera): Float {
    // A wide screen shows more ground from the same distance
    val limit = FIRST_SEEN / max(1.0, camera.aspect)
    val t = ((limit - camera.distance) / (limit * (1 - FULL))).coerceIn(0.0, 1.0)
    return (t * t * (3 - 2 * t)).toFloat()
}
