package io.github.jacquesfize.hikewithvertigo.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream

/** Results recorded from the web app, see tools/golden. NaN and Infinity are strings there. */
object Golden {
    private val dir = File(System.getProperty("testdata"), "dent-de-crolles")
    val json = Json { ignoreUnknownKeys = true; isLenient = true; allowSpecialFloatingPointValues = true }
    fun bytes(name: String): ByteArray = GZIPInputStream(File(dir, name).inputStream()).use { it.readBytes() }
    fun text(name: String) = bytes("$name.json.gz").decodeToString()
    val gpx by lazy { json.decodeFromString<ParsedGpx>(text("gpx")) }
    val analysis by lazy { json.decodeFromString<TrekAnalysis>(text("analysis")) }
    val osm by lazy { json.decodeFromString<GoldenOsm>(text("osm")) }
    val scored by lazy { json.decodeFromString<Map<PresetKey, GoldenScore>>(text("scored")) }
    val terrain by lazy { json.decodeFromString<GoldenTerrain>(text("terrain")) }
    /** In the order of the terrain chunks. */
    val grids: List<HeightGrid> by lazy {
        val floats = ByteBuffer.wrap(bytes("grids.f32.gz")).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        json.decodeFromString<List<GoldenGrid>>(text("grids")).map { g ->
            HeightGrid(g.bounds, g.width, g.height, FloatArray(g.bytes / 4).also(floats::get), g.source, g.patched)
        }
    }
}

@Serializable class GoldenAnswer(val elements: List<OsmElement>)
@Serializable class GoldenOsm(val query: String, val answer: GoldenAnswer, val facts: List<OsmFacts>)
@Serializable class GoldenGrid(val bounds: Bounds, val width: Int, val height: Int, val source: TerrainSource, val patched: Double, val bytes: Int)
@Serializable class GoldenRamp(val from: Double, val to: Double)
@Serializable class GoldenDetail(
    val factor: FactorKey, val value: Double, val side: Side? = null, val ramp: GoldenRamp? = null,
    val full: Double, val effect: Double, val weight: Double, val points: Int,
)
@Serializable class GoldenPoint(val factors: List<GoldenDetail>, val score: Int)
@Serializable class GoldenScore(val scores: List<Float>, val levels: List<Int>, val sections: List<Section>, val points: List<GoldenPoint>)
@Serializable class GoldenSteps(val cell: Double, val data: List<Float>)
@Serializable class GoldenCell(val wanted: Double, val cell: Double)
@Serializable class GoldenTerrain(
    val width: Int, val height: Int, val ign: List<Float>, val world: List<Float>, val patched: List<Float>, val trimmed: List<Float>,
    val shrunk: List<Float>, val unstepped: List<GoldenSteps>, val lattice: List<GoldenCell>,
)
