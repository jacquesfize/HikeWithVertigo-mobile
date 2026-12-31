package io.github.jacquesfize.hikewithvertigo

import android.app.Application
import android.graphics.Bitmap
import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.LonLat
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.explainPoint
import io.github.jacquesfize.hikewithvertigo.core.loadGrid
import io.github.jacquesfize.hikewithvertigo.core.runAnalysis
import io.github.jacquesfize.hikewithvertigo.core.scoreTrek
import io.github.jacquesfize.hikewithvertigo.data.GpxReader
import io.github.jacquesfize.hikewithvertigo.data.HikeSaver
import io.github.jacquesfize.hikewithvertigo.data.Http
import io.github.jacquesfize.hikewithvertigo.data.MapTiles
import io.github.jacquesfize.hikewithvertigo.data.NetworkHeights
import io.github.jacquesfize.hikewithvertigo.data.OverpassClient
import io.github.jacquesfize.hikewithvertigo.data.SavedHikes
import io.github.jacquesfize.hikewithvertigo.data.SavedOsm
import io.github.jacquesfize.hikewithvertigo.data.WatchedHeights
import io.github.jacquesfize.hikewithvertigo.exports.Exports
import io.github.jacquesfize.hikewithvertigo.position.HikeButton
import io.github.jacquesfize.hikewithvertigo.position.Hikes
import io.github.jacquesfize.hikewithvertigo.position.Position
import io.github.jacquesfize.hikewithvertigo.position.PositionBar
import io.github.jacquesfize.hikewithvertigo.position.PositionButton
import io.github.jacquesfize.hikewithvertigo.render.OverviewView
import io.github.jacquesfize.hikewithvertigo.render.SceneSource
import io.github.jacquesfize.hikewithvertigo.state.OfflineHikes
import io.github.jacquesfize.hikewithvertigo.state.StoredTexts
import io.github.jacquesfize.hikewithvertigo.state.TrekLoader
import io.github.jacquesfize.hikewithvertigo.state.isOffline
import io.github.jacquesfize.hikewithvertigo.ui.AppParts
import io.github.jacquesfize.hikewithvertigo.ui.OfflinePart
import io.github.jacquesfize.hikewithvertigo.ui.Slots
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class HikeApplication : Application() {
    /** Apart from the rest: the service of a hike needs neither network nor map. */
    internal val hikes by lazy { Hikes(this) }
    val services by lazy { Services(this) }
}

/** Joins the modules. One for the whole app: request limits and downloaded terrain are shared by the analysis and the map. */
class Services(context: HikeApplication) {
    private val saved = SavedHikes(File(context.filesDir, "offline"))
    private val http = Http(BuildConfig.VERSION_NAME, context::isOffline, saved.answers, File(context.cacheDir, "http"))
    private val heights = NetworkHeights(http)
    private val overpass = SavedOsm(saved, OverpassClient(http))
    private val tiles = MapTiles(http)
    val offline = OfflineHikes(context, saved, HikeSaver(http, saved))

    private val loader = TrekLoader { gpx, onProgress ->
        val parsed = withContext(Dispatchers.Default) { GpxReader.parse(gpx.inputStream()) }
        val watched = WatchedHeights(heights)
        val trek = runAnalysis(parsed, watched, overpass, onProgress)
        // Gaps hide difficult sections. A saved hike has none unless it is damaged or unfinished, and a weak
        // signal in the mountains counts as a network: never show it with gaps
        watched.fault?.let { if (context.isOffline() || saved.holds(gpx)) throw it }
        trek
    }

    private val scene = object : SceneSource {
        override suspend fun terrain(bounds: Bounds, origin: LonLat, cellSize: Double) = loadGrid(heights, bounds, origin, cellSize)
        override suspend fun map(layer: MapLayer, bounds: Bounds, origin: LonLat, whole: Boolean): Bitmap = tiles.load(layer, bounds, origin, whole)
    }

    private val exports = Exports()
    private val position = Position(context, context.hikes, StoredTexts(context))
    private val slots = Slots(
        savedHikes = { OfflinePart(offline) }, exports = { exports.Buttons(it) }, position = { PositionButton(position) },
        positionBar = { trek, scored -> PositionBar(position, trek, scored) }, hike = { HikeButton(position) }, here = position,
    )

    val parts = AppParts(loader, ::scoreTrek, ::explainPoint, { OverviewView(it, scene).also(exports::follow) }, slots)
}
