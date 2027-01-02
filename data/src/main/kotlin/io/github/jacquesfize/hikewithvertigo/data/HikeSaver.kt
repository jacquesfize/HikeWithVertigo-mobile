package io.github.jacquesfize.hikewithvertigo.data

import io.github.jacquesfize.hikewithvertigo.core.Analysis
import io.github.jacquesfize.hikewithvertigo.core.Area
import io.github.jacquesfize.hikewithvertigo.core.HeightSource
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.OsmSource
import io.github.jacquesfize.hikewithvertigo.core.PresetKey
import io.github.jacquesfize.hikewithvertigo.core.TrekAnalysis
import io.github.jacquesfize.hikewithvertigo.core.VertigoSettings
import io.github.jacquesfize.hikewithvertigo.core.allAreas
import io.github.jacquesfize.hikewithvertigo.core.closeMapHelps
import io.github.jacquesfize.hikewithvertigo.core.closeMaps
import io.github.jacquesfize.hikewithvertigo.core.fetchPlants
import io.github.jacquesfize.hikewithvertigo.core.loadLattice
import io.github.jacquesfize.hikewithvertigo.core.presetSettings
import io.github.jacquesfize.hikewithvertigo.core.runAnalysis
import io.github.jacquesfize.hikewithvertigo.core.scoreTrek
import io.github.jacquesfize.hikewithvertigo.core.sectionArea
import io.github.jacquesfize.hikewithvertigo.core.terrainChunks
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/** With this many failures the service is down: asking on would only burden it. */
private const val MAX_FAULTS = 40
/** Usual size of a tile in the mountains, bytes. Measured around the Dent de Crolles. */
private const val PLAN_TILE = 30_000L
private const val PHOTO_TILE = 14_000L

/** [answers]: blocks and tiles the whole hike needs. [bytes]: still to download, roughly. */
class Estimate(val answers: Int, val bytes: Long)

enum class SaveResult {
    DONE,
    /** Something could not be downloaded; trying again later completes it. */
    INCOMPLETE,
    /** No room left. Trying again is useless until some is made. */
    STORAGE,
    /** The hike was deleted, or its GPX is damaged. */
    GONE,
}

/** Downloads what a hike needs, by doing exactly what opening it does. */
class HikeSaver(private val http: Http, private val hikes: SavedHikes, private val osm: OsmSource = OverpassClient(http)) {
    /** One hike at a time: each terrain needs a lot of memory, and the services are free and shared. */
    private val turn = Mutex()

    /** Goes through the same loaders with invented answers, so without network. */
    suspend fun estimate(trek: TrekAnalysis, settings: VertigoSettings): Estimate = withContext(Dispatchers.Default) {
        val dry = DryAnswers()
        val pretend = Http("dry", { true }, dry, null, NO_NETWORK, Limits())
        val heights = NetworkHeights(pretend, SMALL_CACHE)
        for (chunk in terrainChunks(trek.samples)) loadLattice(heights, chunk.bounds, trek.origin, Analysis.TERRAIN_CELL)
        fetchAreas(trek, settings, heights, MapTiles(pretend), CoverTiles(pretend))
        val left = withContext(Dispatchers.IO) { dry.asked.filterKeys { !hikes.has(it) } }
        Estimate(dry.asked.size, left.values.sum())
    }

    /** Starts or resumes: what is already saved is not asked for again. [onProgress] may come from any thread. */
    suspend fun download(id: String, onProgress: (Double) -> Unit = {}): SaveResult = turn.withLock {
        withContext(Dispatchers.IO) { hikes.clean() }
        val hike = hikes.describe(id) ?: return SaveResult.GONE
        val (_, gpx) = hikes.gpx(id) ?: return SaveResult.GONE
        val known = try {
            withContext(Dispatchers.IO) { hikes.startList(id) }
        } catch (_: IOException) {
            hikes.interrupted(id, SaveFault.STORAGE)
            return SaveResult.STORAGE
        }
        hikes.interrupted(id, null)
        var whole = false
        val recorder = Recorder(id, known) { count -> onProgress((count.toDouble() / maxOf(hike.planned, count + 1)).coerceAtMost(0.99)) }
        coroutineScope {
            val work = launch(Dispatchers.Default, CoroutineStart.LAZY) { whole = attempt { fetch(id, gpx, hike.settings, recorder) }.getOrDefault(false) }
            recorder.work = work
            work.join()
        }
        val result = recorder.stopped ?: if (whole && recorder.missing == 0) SaveResult.DONE else SaveResult.INCOMPLETE
        try {
            if (result == SaveResult.DONE) hikes.finish(id, recorder.keys)
            else hikes.interrupted(id, if (result == SaveResult.STORAGE) SaveFault.STORAGE else SaveFault.NETWORK)
            result
        } catch (_: IOException) {
            hikes.interrupted(id, SaveFault.STORAGE)
            SaveResult.STORAGE
        }
    }

    /** @return whether OpenStreetMap answered and the terrain was complete; the recorder knows about the rest. */
    private suspend fun fetch(id: String, gpx: ByteArray, settings: VertigoSettings, recorder: Recorder): Boolean {
        val recording = http.recording(recorder)
        val heights = NetworkHeights(recording, SMALL_CACHE)
        val source = OsmSource { query ->
            val answer = hikes.osm(query) ?: osm.query(query)
            if (answer != null) try {
                hikes.keepOsm(id, query, answer)
            } catch (e: IOException) {
                recorder.stop(SaveResult.STORAGE)
                throw e
            }
            answer
        }
        val trek = runAnalysis(GpxReader.parse(gpx.inputStream()), heights, source)
        // The sections would not be the right ones
        if (recorder.missing > 0) return false
        fetchAreas(trek, settings, heights, MapTiles(recording), CoverTiles(recording))
        return trek.osmAvailable
    }

    private inner class Recorder(private val id: String, private val known: Set<String>, private val onKept: (Int) -> Unit) : AnswerRecorder {
        lateinit var work: Job
        val keys: MutableSet<String> = ConcurrentHashMap.newKeySet()
        private val failed: MutableSet<String> = ConcurrentHashMap.newKeySet()
        val missing get() = failed.size
        @Volatile var stopped: SaveResult? = null
            private set

        fun stop(why: SaveResult) {
            stopped = stopped ?: why
            work.cancel()
        }

        override suspend fun keep(url: String, answer: StoredAnswer) = withContext(Dispatchers.IO) {
            val key = hikes.key(url)
            try {
                if (!hikes.keepAnswer(id, key, answer, listed = key in known || key in keys)) return@withContext stop(SaveResult.GONE)
            } catch (e: IOException) {
                stop(SaveResult.STORAGE)
                throw e
            }
            failed -= url
            if (keys.add(key)) onKept(keys.size)
        }

        override fun fail(url: String) {
            failed += url
            if (failed.size > MAX_FAULTS) stop(SaveResult.INCOMPLETE)
        }
    }

    private companion object {
        /** Areas come one after the other and share few blocks; the files answer for the rest. */
        const val SMALL_CACHE = 16L * 1024 * 1024
        val NO_NETWORK: OkHttpClient = OkHttpClient.Builder().addInterceptor { throw IOException("Estimate only") }.build()
    }
}

/** What the views can load: the presets are one tap away, and each finds other sections. */
internal fun savedAreas(trek: TrekAnalysis, settings: VertigoSettings): List<Area> = allAreas(trek, savedSections(trek, settings))

private fun savedSections(trek: TrekAnalysis, settings: VertigoSettings) =
    (listOf(settings) + PresetKey.entries.map(::presetSettings)).flatMap { scoreTrek(trek, it).sections }

/** Failures are counted by the recorder. OpenStreetMap tiles are left out: their policy forbids it. */
private suspend fun fetchAreas(trek: TrekAnalysis, settings: VertigoSettings, heights: HeightSource, tiles: MapTiles, cover: CoverTiles) {
    // Trees are only shown up close
    val close = savedSections(trek, settings).mapTo(HashSet()) { sectionArea(trek, it) }
    // One area at a time: each terrain needs a lot of memory
    for (area in savedAreas(trek, settings)) coroutineScope {
        launch { attempt { loadLattice(heights, area.bounds, trek.origin, area.cell) } }
        if (area in close) launch { attempt { fetchPlants(heights, area.bounds, trek.origin) { z, x, y -> attempt { cover.fetch(z, x, y) } } } }
        for (layer in listOf(MapLayer.IGN, MapLayer.PHOTO)) launch {
            attempt { tiles.fetch(layer, area.bounds, trek.origin) }
            // One after the other: neighbours share most of their tiles
            if (area in close && closeMapHelps(layer, area.bounds)) for (bounds in closeMaps(trek, area.bounds)) {
                attempt { tiles.fetch(layer, bounds, trek.origin, close = true) }
            }
        }
    }
}

/** Answers everything with a flat ground and an empty tile, and notes the size to expect. */
private class DryAnswers : AnswerStore {
    val asked = ConcurrentHashMap<String, Long>()

    override suspend fun read(url: String): StoredAnswer {
        val address = url.toHttpUrl()
        val width = address.queryParameter("WIDTH")?.toInt()
        if (width == null) {
            asked[url] = if (address.queryParameter("FORMAT") == "image/jpeg") PHOTO_TILE else PLAN_TILE
            return StoredAnswer(200, PIXEL)
        }
        val body = ByteArray(width * address.queryParameter("HEIGHT")!!.toInt() * 4)
        asked[url] = body.size.toLong()
        return StoredAnswer(200, body)
    }

    private companion object {
        val PIXEL: ByteArray = Base64.getDecoder()
            .decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==")
    }
}
