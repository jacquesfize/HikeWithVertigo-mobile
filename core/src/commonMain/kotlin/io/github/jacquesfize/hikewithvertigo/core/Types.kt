package io.github.jacquesfize.hikewithvertigo.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Shared contracts. Everything spatial uses one local frame:
 * Web Mercator metres minus the trek origin, multiplied by cos(origin latitude).
 * x = east, y = north, in (very nearly) true metres. Track, terrain and map tiles
 * all share it, so they line up exactly.
 */

@Serializable data class LonLat(val lon: Double, val lat: Double)
data class Point(val x: Double, val y: Double)
@Serializable data class Bounds(val minX: Double, val minY: Double, val maxX: Double, val maxY: Double)

@Serializable data class GpxPoint(val lon: Double, val lat: Double, val ele: Double? = null)
@Serializable data class ParsedGpx(val name: String?, val segments: List<List<GpxPoint>>)
enum class GpxErrorCode { INVALID, EMPTY, TOO_SHORT, TOO_LONG }
class GpxException(val code: GpxErrorCode) : Exception(code.name)

/** One point every ~10 m along the trail. */
@Serializable
data class TrackSample(
    val x: Double,
    val y: Double,
    val lon: Double,
    val lat: Double,
    /** Terrain height in metres (GPX height if the terrain is unknown there, NaN if neither is known). */
    val ele: Double,
    /** Metres walked since the start; gaps between segments are not counted. */
    val dist: Double,
    /** Index of the GPX segment. Never draw or measure across two segments. */
    val segment: Int,
)

@Serializable
enum class TerrainSource {
    @SerialName("ign") IGN,
    @SerialName("terrarium") TERRARIUM,
    /** Only for a whole trek: part of the trail has IGN terrain. */
    @SerialName("mixed") MIXED,
}

/** Heights at cell centres. Row 0 is the NORTH edge. NaN = unknown. */
class HeightGrid(
    val bounds: Bounds,
    val width: Int,
    val height: Int,
    val data: FloatArray,
    val source: TerrainSource,
    /** Share of the grid that IGN does not cover, 0-1. */
    val patched: Double = 0.0,
)

/** Height at a local position. NaN if unknown. */
fun interface HeightAt { fun at(x: Double, y: Double): Double }

@Serializable
enum class Equipment {
    @SerialName("via-ferrata") VIA_FERRATA,
    @SerialName("ladder") LADDER,
    @SerialName("cable") CABLE,
    @SerialName("assisted") ASSISTED,
    @SerialName("bridge") BRIDGE,
    /** Shown only: wide and with parapets, so never in [PointMetrics.equipment] nor in the score. */
    @SerialName("road-bridge") ROAD_BRIDGE,
}

@Serializable
enum class Side {
    @SerialName("left") LEFT,
    @SerialName("right") RIGHT,
    @SerialName("both") BOTH,
}

/** Raw facts at one sample, independent from the person's settings. */
@Serializable
data class PointMetrics(
    /** Largest drop below the path within reach on each side, metres, >= 0. */
    val dropLeft: Double,
    val dropRight: Double,
    /** Steepest downward slope on each side, degrees 0-90. */
    val slopeLeft: Double,
    val slopeRight: Double,
    /** Distance from the path to where that steep ground begins, metres. */
    val edgeLeft: Double,
    val edgeRight: Double,
    /** Along the track, degrees; negative = walking down. */
    val gradient: Double,
    val equipment: List<Equipment> = emptyList(),
    /** Shown only, never scored. */
    val roadBridge: Boolean = false,
    /** SAC grade 1-6 from OpenStreetMap, null if unknown. */
    val sac: Int? = null,
)

@Serializable
data class TrekStats(val length: Double, val ascent: Double, val descent: Double, val minEle: Double, val maxEle: Double)

@Serializable
data class TrekAnalysis(
    val name: String?,
    val origin: LonLat,
    val bounds: Bounds,
    val samples: List<TrackSample>,
    /** Same length and order as samples. */
    val metrics: List<PointMetrics>,
    val stats: TrekStats,
    val terrain: TerrainSource,
    /** False when OpenStreetMap could not be reached: terrain-only analysis. */
    val osmAvailable: Boolean,
)

enum class AnalysisStep { TERRAIN, OSM, METRICS }
data class AnalysisProgress(val step: AnalysisStep, val ratio: Double)

@Serializable
enum class FactorKey {
    @SerialName("drop") DROP,
    @SerialName("slope") SLOPE,
    @SerialName("ridge") RIDGE,
    @SerialName("descent") DESCENT,
    @SerialName("equipment") EQUIPMENT,
}

@Serializable
enum class PresetKey {
    @SerialName("uneasy") UNEASY,
    @SerialName("sensitive") SENSITIVE,
    @SerialName("very") VERY,
}

/** [weights]: how much each factor bothers the person, 0-1. Always holds every factor. */
@Serializable
data class VertigoSettings(val preset: PresetKey, val weights: Map<FactorKey, Double>)

@Serializable
data class Reason(
    val factor: FactorKey,
    /** Metres for drop and ridge, degrees for slope and descent, 0 for equipment. */
    val value: Double,
    val side: Side? = null,
    val equipment: List<Equipment>? = null,
)

@Serializable
data class Section(
    /** Stable for a given start and end, e.g. "120-164". */
    val id: String,
    /** Inclusive sample indexes. */
    val start: Int,
    val end: Int,
    val startDist: Double,
    val endDist: Double,
    val length: Double,
    /** 1 noticeable, 2 difficult, 3 very difficult, 4 extreme. */
    val level: Int,
    val peakScore: Double,
    val peak: Int,
    val maxDrop: Double,
    val side: Side,
    /** Most important first. */
    val reasons: List<Reason>,
)

class ScoredTrek(
    /** 0-100 per sample. */
    val scores: FloatArray,
    /** Per sample, 0-4; equals 0 outside sections. */
    val levels: IntArray,
    val sections: List<Section>,
)

enum class MapLayer { IGN, PHOTO, OSM }

/** Hardest point of a section on the overview, in pixels. Not visible when off screen or behind a mountain. */
data class Spot(val id: String, val x: Float, val y: Float, val visible: Boolean)
