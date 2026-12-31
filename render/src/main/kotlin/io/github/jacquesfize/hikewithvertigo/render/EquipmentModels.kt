package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.BridgeSpan
import io.github.jacquesfize.hikewithvertigo.core.Equipment
import io.github.jacquesfize.hikewithvertigo.core.HeightAt
import io.github.jacquesfize.hikewithvertigo.core.Point
import io.github.jacquesfize.hikewithvertigo.core.TrekAnalysis
import io.github.jacquesfize.hikewithvertigo.core.bridgeSpan
import io.github.jacquesfize.hikewithvertigo.core.equipmentMarks
import io.github.jacquesfize.hikewithvertigo.core.equipmentStretches
import io.github.jacquesfize.hikewithvertigo.core.headingAt
import io.github.jacquesfize.hikewithvertigo.core.isBridge
import io.github.jacquesfize.hikewithvertigo.core.overBridges
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Colours of the models, by number: wood, plank, steel, rope, rock, stone. */
internal val MODEL_COLORS = longArrayOf(0xFFB9803F, 0xFFD9A860, 0xFF4A5A62, 0xFF12343B, 0xFFA7B0B3, 0xFFC9C4B5)
private const val WOOD = 0
private const val PLANK = 1
private const val STEEL = 2
private const val ROPE = 3
private const val ROCK = 4
private const val STONE = 5

/** Length of a model along the trail, metres. */
internal const val MODEL_LENGTH = 14.0
/** From afar a real footbridge would be invisible: on the overview, models never get shorter than this, dp. */
internal const val MIN_MODEL = 46.0
/** Posts go on below the ground, which is rarely flat. */
private const val FOOT = -3.0

/** [aside]: metres from the path. [deck]: height of what is walked on. [top]: where the sign floats, before scaling. */
private class Look3d(val scale: Double, val top: Double, val aside: Double = 0.0, val deck: Double = 0.0, /** Follows the slope of the trail. */ val tilted: Boolean = false)

/**
 * A model stands beside the path, close to human size: walking through a rock or a ladder would be confusing.
 * Bridges are walked on, so their deck lies on the ground instead. Ladders and rock faces stay upright; the others
 * follow the slope, or a bridge would end in the air.
 */
private val LOOKS = mapOf(
    Equipment.VIA_FERRATA to Look3d(0.45, 12.0, aside = 5.0), Equipment.LADDER to Look3d(0.4, 12.0, aside = 2.2),
    Equipment.CABLE to Look3d(0.3, 5.5, aside = 1.4, tilted = true), Equipment.ASSISTED to Look3d(0.27, 5.5, aside = 1.2, tilted = true),
    Equipment.BRIDGE to Look3d(0.45, 6.0, deck = 1.4, tilted = true), Equipment.ROAD_BRIDGE to Look3d(0.8, 4.0, deck = 1.4, tilted = true),
)

/**
 * Models are symbols, not surveys: OpenStreetMap gives a place and a kind, not a shape.
 * x runs along the trail, y is up, z is to the right. Only bridges use [length]: they reach from bank to bank.
 */
internal fun buildModel(kind: Equipment, length: Double = MODEL_LENGTH): MeshBuilder = MeshBuilder().apply {
    when (kind) {
        Equipment.BRIDGE -> {
            val end = length / 2 - 0.5
            // More planks and ropes on a longer bridge, up to what can be told apart
            val planks = min(150, (length / 1.2).roundToInt())
            val hangers = (length / 1.6).roundToInt().coerceIn(9, 80)
            val pitch = length / planks
            /** Height of the hanging ropes above the deck. */
            fun sag(x: Double) = 2.4 + 2.6 * (x / end) * (x / end)
            val xs = List(hangers) { -end + it * 2 * end / (hangers - 1) }
            for (i in 0 until planks) box(Vec3(pitch * 0.8, 0.35, 4.0), Vec3((i + 0.5) * pitch - length / 2, 1.2, 0.0), PLANK)
            for (z in listOf(-2.0, 2.0)) {
                box(Vec3(length, 0.4, 0.35), Vec3(0.0, 0.85, z * 0.85), WOOD)
                for (x in listOf(-end, end)) box(Vec3(0.6, 5.2 - FOOT, 0.6), Vec3(x, (5.2 + FOOT) / 2, z), WOOD)
                rope(xs.map { Vec3(it, sag(it), z) }, 0.16, ROPE)
                for (x in xs.subList(1, xs.size - 1)) bar(Vec3(x, 1.2, z), Vec3(x, sag(x), z), 0.09, ROPE)
            }
        }
        Equipment.LADDER -> {
            // Leans towards +x, the uphill side
            fun at(y: Double, z: Double) = Vec3(-1.8 + y * 0.3, y, z)
            for (z in listOf(-1.4, 1.4)) bar(at(FOOT, z), at(11.0, z), 0.28, STEEL)
            for (i in 0..8) bar(at(1 + i * 1.15, -1.4), at(1 + i * 1.15, 1.4), 0.2, STEEL)
        }
        Equipment.CABLE -> {
            val posts = listOf(-6.5, -2.2, 2.2, 6.5)
            for (x in posts) {
                bar(Vec3(x, FOOT, 0.0), Vec3(x, 4.0, 0.0), 0.26, STEEL)
                box(Vec3(0.8, 0.8, 0.8), Vec3(x, 4.0, 0.0), STEEL)
            }
            for ((a, b) in posts.zipWithNext()) rope(listOf(Vec3(a, 4.0, 0.0), Vec3((a + b) / 2, 2.9, 0.0), Vec3(b, 4.0, 0.0)), 0.2, ROPE)
        }
        Equipment.VIA_FERRATA -> {
            // Iron steps and a cable up a piece of rock face
            box(Vec3(3.0, 11 - FOOT, 7.0), Vec3(2.0, (11 + FOOT) / 2, 0.0), ROCK)
            box(Vec3(3.0, 7 - FOOT, 4.0), Vec3(2.6, (7 + FOOT) / 2, 4.5), ROCK)
            for (i in 0..5) {
                val y = 1.2 + i * 1.7
                val z = if (i % 2 == 1) 0.1 else -1.5
                bar(Vec3(-0.4, y, z - 0.9), Vec3(-0.4, y, z + 0.9), 0.22, STEEL)
                for (d in listOf(-0.9, 0.9)) bar(Vec3(-0.4, y, z + d), Vec3(0.6, y, z + d), 0.2, STEEL)
            }
            rope(listOf(Vec3(-0.2, 0.0, 2.4), Vec3(-0.5, 3.5, 2.0), Vec3(-0.2, 7.0, 2.5), Vec3(-0.2, 10.8, 2.0)), 0.18, ROPE)
        }
        Equipment.ROAD_BRIDGE -> {
            box(Vec3(length, 0.8, 7.0), Vec3(0.0, 1.0, 0.0), STONE)
            for (z in listOf(-3.3, 3.3)) box(Vec3(length, 1.3, 0.5), Vec3(0.0, 2.0, z), ROCK)
            for (x in listOf(1 - length / 2, length / 2 - 1)) box(Vec3(2.0, 1 - FOOT, 6.6), Vec3(x, (1 + FOOT) / 2, 0.0), ROCK)
        }
        Equipment.ASSISTED -> {
            for (x in listOf(-6.0, -2.0, 2.0, 6.0)) box(Vec3(0.55, 4 - FOOT, 0.55), Vec3(x, (4 + FOOT) / 2, 0.0), WOOD)
            box(Vec3(13.4, 0.5, 0.7), Vec3(0.0, 4.0, 0.0), PLANK)
            box(Vec3(13.4, 0.35, 0.35), Vec3(0.0, 2.2, 0.0), PLANK)
        }
    }
}

/** The icon of one piece of equipment, floating over its model. */
internal class Sign(val kind: Equipment, val position: Vec3, /** Signs under it at the same place. */ val stack: Int)

/** Equipment standing in one block of terrain. */
internal class EquipmentModels(
    /** All models together, null when there is none. */
    val mesh: MeshBuilder?,
    val signs: List<Sign>,
    /** The ground the trail must follow: over the bridges. */
    val surface: HeightAt,
)

/** Equipment of one place: one model, under the signs of all. */
internal class Gear(var kind: Equipment, val index: Int, var span: BridgeSpan?, val signs: MutableList<Equipment>) {
    /** Metres along the trail. A bridge has its real length. */
    val length get() = span?.let { 2 * it.half } ?: MODEL_LENGTH
}

/** The equipment of the trail, only what stands inside [area] when given. */
internal fun gearOf(trek: TrekAnalysis, area: Bounds? = null): List<Gear> {
    val samples = trek.samples
    val list = mutableListOf<Gear>()
    for (m in equipmentMarks(equipmentStretches(samples, trek.metrics), samples)) {
        // A long bridge may start in the area and end far outside
        val range = if (m.kind.isBridge) m.start..m.end else m.index..m.index
        if (area != null && range.none { area.holds(samples[it]) }) continue
        val span = if (m.kind.isBridge) bridgeSpan(samples, m.start, m.end) else null
        // Two models at one place would hide each other: the first stands for all, under every sign
        val shared = if (m.stack > 0) list.find { it.index == m.index } else null
        if (shared == null) list += Gear(m.kind, m.index, span, mutableListOf(m.kind))
        else {
            shared.signs += m.kind
            // The trail needs its bridge, whatever else is there
            if (span != null && shared.span == null) {
                shared.kind = m.kind
                shared.span = span
            }
        }
    }
    return list
}

/** Which way a model faces on the ground it was given. */
private class Pose(gear: Gear, trek: TrekAnalysis, ground: HeightAt) {
    private val span = gear.span
    private val sample = trek.samples[gear.index]
    private val height = { px: Double, py: Double -> ground.at(px, py).let { if (it.isNaN()) sample.ele else it } }
    val heading: Point = span?.heading ?: headingAt(trek.samples, gear.index, 1)
    private val x = span?.x ?: sample.x
    private val y = span?.y ?: sample.y
    private val half = gear.length / 2
    private val low = along(-half * 0.99)
    private val rise = along(half * 0.99) - low
    private val tilted = LOOKS.getValue(gear.kind).tilted
    val tilt = if (tilted) atan2(rise, 2 * half).coerceIn(-0.9, 0.9) else 0.0
    // Ladders and rock faces are climbed: they lean on the higher side
    val facing = atan2(heading.y, heading.x) + if (!tilted && rise < 0) PI else 0.0

    private fun along(d: Double) = height(x + heading.x * d, y + heading.y * d)

    /** The point of the ground it stands on, [aside] metres from the path. A bridge goes from bank to bank, even when the ground rises in between. */
    fun foot(aside: Double): Vec3 = if (span != null) toWorld(x, y, low + rise / 2) else listOf(1, -1).map { side ->
        val px = x + heading.y * aside * side
        val py = y - heading.x * aside * side
        toWorld(px, py, height(px, py))
    }.maxBy { it.y } // Beside the path means on the higher side: the other one may be a void

    fun turn(v: Vec3): Vec3 {
        val raised = Vec3(v.x * cos(tilt) - v.y * sin(tilt), v.x * sin(tilt) + v.y * cos(tilt), v.z)
        return Vec3(raised.x * cos(facing) + raised.z * sin(facing), raised.y, raised.z * cos(facing) - raised.x * sin(facing))
    }
}

/** Stands the models at eye level on the ground, only those inside [area]. */
internal fun placeEquipment(trek: TrekAnalysis, area: Bounds, terrain: HeightAt, origin: Vec3): EquipmentModels {
    val list = gearOf(trek, area)
    val ground = overBridges(terrain, list.mapNotNull { it.span })
    val mesh = MeshBuilder(origin)
    val signs = mutableListOf<Sign>()
    for (gear in list) {
        val top = stand(gear, trek, ground, mesh) ?: continue
        gear.signs.forEachIndexed { i, kind -> signs += Sign(kind, top, i) }
    }
    return EquipmentModels(mesh.takeIf { it.count > 0 }, signs, ground)
}

/** Adds one model to the mesh and tells where its sign floats. Null where no height is known. */
private fun stand(gear: Gear, trek: TrekAnalysis, ground: HeightAt, mesh: MeshBuilder): Vec3? {
    val look = LOOKS.getValue(gear.kind)
    val bridge = gear.span != null
    val pose = Pose(gear, trek, ground)
    val foot = pose.foot(look.aside)
    if (!foot.y.isFinite() || !pose.tilt.isFinite()) return null
    // The deck lies just under the trail; on a slope it is thicker when measured vertically
    val at = foot.copy(y = foot.y - look.deck * look.scale / cos(pose.tilt) - if (bridge) 0.05 else 0.0)

    val scale = look.scale
    val stretch = if (bridge) max(1.0, scale * MODEL_LENGTH / gear.length) else scale
    mesh.add(
        buildModel(gear.kind, gear.length),
        { at + pose.turn(Vec3(it.x * stretch, it.y * scale, it.z * scale)) }, { pose.turn(Vec3(it.x / stretch, it.y / scale, it.z / scale)) },
    )
    return at.copy(y = at.y + look.top * scale)
}

/** One model of the overview, whose size follows the camera. */
internal class StandingModel(val gear: Gear, val mesh: MeshData, trek: TrekAnalysis, ground: HeightAt) {
    private val look = LOOKS.getValue(gear.kind)
    private val pose = Pose(gear, trek, ground)
    /** On the trail itself, unlike at eye level: from afar, the trail is drawn over it. */
    private val base = pose.foot(0.0).let { it.copy(y = it.y - look.deck / cos(pose.tilt) - if (gear.span != null) 0.05 else 0.0) }
    val known get() = base.y.isFinite() && pose.tilt.isFinite()

    private fun scale(camera: Camera) = max(1.0, MIN_MODEL * camera.unit((camera.position - base).length) / MODEL_LENGTH)

    fun layer(camera: Camera): ModelLayer {
        val scale = scale(camera)
        // A bridge has its real length, unless it would be too small to see
        val stretch = if (gear.span != null) max(1.0, scale * MODEL_LENGTH / gear.length) else scale
        val axes = listOf(Vec3(1.0, 0.0, 0.0) to stretch, Vec3(0.0, 1.0, 0.0) to scale, Vec3(0.0, 0.0, 1.0) to scale)
        return ModelLayer(mesh, base, axes.map { (axis, k) -> pose.turn(axis) * k }, axes.map { (axis, k) -> pose.turn(axis) * (1 / k) })
    }

    /** Where its signs float. */
    fun top(camera: Camera) = base.copy(y = base.y + look.top * scale(camera))
}

/** The meshes of all models, those of the same shape sharing one. */
internal fun buildModels(list: List<Gear>): Map<Gear, MeshData> {
    val shapes = mutableMapOf<Pair<Equipment, Double>, MeshData>()
    return list.associateWith { shapes.getOrPut(it.kind to it.length) { buildModel(it.kind, it.length).build() } }
}
