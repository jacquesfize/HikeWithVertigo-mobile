package io.github.jacquesfize.hikewithvertigo.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Terrain is loaded in tiles along the trail, never as one grid; longest side in metres. */
private const val CHUNK = 400.0
/** Rays start up to the GPS error off the track; the rest is interpolation margin. */
private const val MARGIN = Analysis.REACH + Analysis.GPS_ERROR + 4
/** Below this share, unknown IGN cells are holes rather than a border. */
private const val MINOR = 0.02
/**
 * Grids worked out at once. Each one holds whole blocks of several megabytes before it is cropped:
 * a long hike would fill the memory of a phone.
 */
private const val AT_ONCE = 8

/** Consecutive samples whose surroundings fit in one terrain request. Indexes are inclusive. */
data class TerrainChunk(val start: Int, val end: Int, val bounds: Bounds)

fun terrainChunks(samples: List<TrackSample>): List<TerrainChunk> {
    if (samples.isEmpty()) return emptyList()
    val chunks = mutableListOf<TerrainChunk>()
    var start = 0
    var box = trackBounds(emptyList())
    samples.forEachIndexed { i, s ->
        val grown = box.with(s)
        if (i > start && grown.longestSide > CHUNK - 2 * MARGIN) {
            chunks += TerrainChunk(start, i - 1, box.pad(MARGIN))
            start = i
            box = Bounds(s.x, s.y, s.x, s.y)
        } else box = grown
    }
    chunks += TerrainChunk(start, samples.size - 1, box.pad(MARGIN))
    return chunks
}

/** Gives the terrain around part of a trail. Throws when nothing is known there. */
fun interface GridLoader {
    suspend fun load(bounds: Bounds, origin: LonLat, cellSize: Double): HeightGrid
}

/**
 * The whole computing, from the file to the raw facts of each point. Throws when no terrain could be loaded.
 * [onProgress] is called from a background thread, one call at a time.
 */
suspend fun runAnalysis(
    gpx: ParsedGpx, heights: HeightSource, osm: OsmSource, onProgress: (AnalysisProgress) -> Unit = {},
): TrekAnalysis = runAnalysis(gpx, GridLoader { bounds, origin, cell -> loadLattice(heights, bounds, origin, cell) }, osm, onProgress)

/** Same, with another way to get the terrain, for tests. */
suspend fun runAnalysis(
    gpx: ParsedGpx, grid: GridLoader, osm: OsmSource, onProgress: (AnalysisProgress) -> Unit = {},
): TrekAnalysis = withContext(Dispatchers.Default) {
    val origin = gpxOrigin(gpx)
    val samples = buildTrack(gpx, origin)
    if (samples.size < 2) throw GpxException(GpxErrorCode.TOO_SHORT)
    val chunks = terrainChunks(samples)

    onProgress(AnalysisProgress(AnalysisStep.TERRAIN, 0.0))
    val matching = async {
        try {
            osm.query(buildQuery(samples))?.let { matchOsm(samples, it, origin) }
        } catch (_: Exception) {
            // Cancelled ourselves, unlike a request that timed out: stop here
            ensureActive()
            null
        }
    }
    var done = 0
    var failure: Exception? = null
    val lock = Mutex()
    val slots = Semaphore(AT_ONCE)
    val grids = chunks.map { chunk ->
        async {
            slots.withPermit {
                val result = try {
                    Result.success(grid.load(chunk.bounds, origin, Analysis.TERRAIN_CELL))
                } catch (e: Exception) {
                    ensureActive()
                    Result.failure(e)
                }
                lock.withLock {
                    failure = result.exceptionOrNull() as Exception? ?: failure
                    onProgress(AnalysisProgress(AnalysisStep.TERRAIN, (++done).toDouble() / chunks.size))
                }
                result.getOrNull()
            }
        }
    }.awaitAll()
    if (grids.all { it == null }) throw failure ?: IllegalStateException("No terrain")

    onProgress(AnalysisProgress(AnalysisStep.OSM, 0.0))
    val facts = matching.await()
    onProgress(AnalysisProgress(AnalysisStep.OSM, 1.0))

    onProgress(AnalysisProgress(AnalysisStep.METRICS, 0.0))
    val nowhere = HeightAt { _, _ -> Double.NaN }
    val terrain = ArrayList<HeightAt>(samples.size)
    chunks.forEachIndexed { k, c ->
        val at = grids[k]?.let(::gridSampler) ?: nowhere
        repeat(c.end - c.start + 1) { terrain += at }
    }
    // Segment ends are kept as the only known heights when a whole segment is underground
    fun inside(i: Int) = samples.getOrNull(i - 1)?.segment == samples[i].segment && samples.getOrNull(i + 1)?.segment == samples[i].segment
    fun inTunnel(i: Int) = facts != null && facts[i].tunnel && inside(i)
    fun onBridge(i: Int) = facts != null && Equipment.BRIDGE in facts[i].equipment && inside(i)
    val result = computeMetrics(samples, ::inTunnel, ::onBridge) { terrain[it] }
    ensureActive()
    val ground = fillGaps(DoubleArray(samples.size) { i ->
        val s = samples[i]
        if (inTunnel(i)) return@DoubleArray Double.NaN
        if (onBridge(i)) return@DoubleArray result.heights[i]
        val h = terrain[i].at(s.x, s.y)
        if (h.isFinite()) h else s.ele
    })
    val placed = samples.mapIndexed { i, s -> s.copy(ele = ground[i]) }
    val metrics = if (facts == null) result.metrics else result.metrics.mapIndexed { i, m ->
        m.copy(equipment = facts[i].equipment, roadBridge = facts[i].roadBridge, sac = facts[i].sac)
    }
    onProgress(AnalysisProgress(AnalysisStep.METRICS, 1.0))

    // A chunk without any terrain also lowers confidence
    val patched = grids.map { it?.patched ?: 1.0 }
    TrekAnalysis(
        name = gpx.name, origin = origin, bounds = trackBounds(placed), samples = placed, metrics = metrics,
        stats = trackStats(placed, result.heights),
        terrain = if (patched.all { it <= MINOR }) TerrainSource.IGN else if (patched.all { it >= 1 }) TerrainSource.TERRARIUM else TerrainSource.MIXED,
        osmAvailable = facts != null,
    )
}
