package io.github.jacquesfize.hikewithvertigo.render

import android.graphics.Bitmap
import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.MapLayer

/*
 * What the main thread asks to draw. The graphics thread reads nothing else, so the two need no lock. It uploads
 * a mesh or picture the first time it sees it, and frees it as soon as a frame no longer holds it.
 */

/** A map picture. Its bitmap is freed once on the graphics card. */
internal class MapImage(bitmap: Bitmap) {
    val width = bitmap.width
    private var pending: Bitmap? = bitmap
    /** Null when already uploaded once. */
    @Synchronized fun take(): Bitmap? = pending.also { pending = null }
}

internal class TerrainLayer(
    val mesh: TerrainMesh,
    /** Null shows heights as soft colours. */
    val image: MapImage?,
    /** Strength of the shading, 0-1. */
    val relief: Float,
    /** Not drawn there: a finer terrain covers it. */
    val hole: Bounds? = null,
    /** Drawn over [image]. */
    val close: CloseMap? = null,
)

/** A sharper map of a smaller place, melting into the other one at its borders. */
internal class CloseMap(val image: MapImage, val bounds: Bounds)

internal class TrailLayer(val geometry: TrailGeometry, val runs: List<Run>, /** Pieces with a dark outline. */ val outlined: Run?)

internal class RingLayer(val geometry: TrailGeometry, val color: Long)

internal enum class Hidden { FAINT, GONE, SHOWN }

/** Sizes and shifts are in pixels, y upwards. [picture] names a drawing of Pictures.kt. */
internal class Sprite(
    val picture: String, val position: Vec3, val width: Float, val height: Float, val shiftY: Float = 0f, val turn: Float = 0f,
    /** What to do where the terrain stands in front. */
    val hidden: Hidden = Hidden.FAINT,
)

/** Coloured triangles around [origin]. The colour numbers of [mesh] point into [colors], 6 at most. */
internal class ColorLayer(val mesh: MeshData, val origin: Vec3, val colors: LongArray, val relief: Float = 0f)

/** A solid thing on the overview: its own [axes], scaled, and those of its normals, from the ground at [position]. */
internal class ModelLayer(val mesh: MeshData, val position: Vec3, val axes: List<Vec3>, val normals: List<Vec3>)

/** [growth]: share of their full size, 0-1. */
internal class PlantLayer(
    val field: PlantField, val growth: Float,
    /** Never drawn over the trail and the signs, whatever stands in front. */
    val behindTrail: Boolean,
)

internal class Frame(
    val camera: Camera,
    val terrains: List<TerrainLayer>,
    val trail: TrailLayer?,
    /** Drawn in this order. */
    val sprites: List<Sprite>,
    /** Width of the contour lines, pixels; 0 hides them. */
    val contours: Float,
    val fogFrom: Double,
    val fogTo: Double,
    /** Pixels per dp. */
    val density: Float,
    /** Circle around the person's position. */
    val ring: RingLayer? = null,
    /** Solid things of the walk. */
    val models: ColorLayer? = null,
    /** The trail as a band on the ground, for the walk. */
    val band: ColorLayer? = null,
    /** Drawn last, over everything. */
    val overlays: List<Overlay> = emptyList(),
    /** Equipment of the overview. The trail is drawn over it. */
    val equipment: List<ModelLayer> = emptyList(),
    /** Shading of [equipment], 0-1. */
    val equipmentRelief: Float = 0f,
    val plants: PlantLayer? = null,
    /** Adds fine grain to the ground at the feet of the camera, where photos have no detail left. */
    val grain: Boolean = false,
)

/** Strength of the shading: photos and maps already carry some of their own. */
internal fun relief(layer: MapLayer?) = when (layer) {
    null -> 0.75f
    MapLayer.PHOTO -> 0.35f
    else -> 0.5f
}
