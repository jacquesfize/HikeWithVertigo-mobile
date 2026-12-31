package io.github.jacquesfize.hikewithvertigo.render

import android.graphics.Bitmap
import io.github.jacquesfize.hikewithvertigo.core.Bounds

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
)

internal class TrailLayer(val geometry: TrailGeometry, val runs: List<Run>, /** Pieces with a dark outline. */ val outlined: Run?)

internal class RingLayer(val geometry: TrailGeometry, val color: Long)

internal enum class Hidden { FAINT, GONE, SHOWN }

/** Sizes and shifts are in pixels, y upwards. [picture] names a drawing of Pictures.kt. */
internal class Sprite(
    val picture: String, val position: Vec3, val width: Float, val height: Float, val shiftY: Float = 0f, val turn: Float = 0f,
    /** What to do where the terrain stands in front. */
    val hidden: Hidden = Hidden.FAINT,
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
)
