package io.github.jacquesfize.hikewithvertigo.core

import kotlinx.serialization.Serializable

/*
 * What :core needs from outside. :data implements these interfaces with the network and the saved hikes.
 * Cancelling the calling coroutine stops every request.
 */

/** The IGN height models. */
enum class IgnModel {
    /** Real 0.5 m ground heights, France only, still a few gaps. */
    LIDAR,
    /** Older model, complete but about 3.3 x 4.7 m, repeated when asked for finer cells. */
    RGE,
    /** Height of trees and buildings above the ground, from the same survey as [LIDAR]. Wrong by 100 m along cliffs. */
    CANOPY,
}

/** Raw heights, one block or tile per call. Unknown heights are NaN. */
interface HeightSource {
    /** One whole lattice block, given in Web Mercator metres. Throws when it cannot be loaded. */
    suspend fun ignBlock(model: IgnModel, mercator: Bounds, width: Int, height: Int): FloatArray
    /** 256 x 256 heights of a world tile, null when it does not exist. Throws for other faults. */
    suspend fun terrariumTile(z: Int, x: Int, y: Int): FloatArray?
}

/** What covers the ground in France, from IGN's CoSIA maps. */
fun interface CoverSource {
    /** The [Cover] of each of the 256 x 256 pixels of a standard tile, by number. Null when it does not exist. Throws for other faults. */
    suspend fun coverTile(z: Int, x: Int, y: Int): ByteArray?
}

@Serializable data class OsmPoint(val lat: Double, val lon: Double)
@Serializable
data class OsmElement(
    /** "way", "node" or "relation". */
    val type: String,
    val id: Long,
    val tags: Map<String, String> = emptyMap(),
    val lat: Double? = null,
    val lon: Double? = null,
    val geometry: List<OsmPoint?> = emptyList(),
)

@Serializable
data class OsmFacts(
    val equipment: List<Equipment> = emptyList(),
    val roadBridge: Boolean = false,
    val sac: Int? = null,
    val tunnel: Boolean = false,
)

fun interface OsmSource {
    /** Runs an Overpass query. Null when no server answers: the analysis then relies on terrain alone. */
    suspend fun query(overpassQl: String): List<OsmElement>?
}
