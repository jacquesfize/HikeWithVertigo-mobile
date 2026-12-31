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
import io.github.jacquesfize.hikewithvertigo.data.Http
import io.github.jacquesfize.hikewithvertigo.data.MapTiles
import io.github.jacquesfize.hikewithvertigo.data.NetworkHeights
import io.github.jacquesfize.hikewithvertigo.data.OverpassClient
import io.github.jacquesfize.hikewithvertigo.position.HikeButton
import io.github.jacquesfize.hikewithvertigo.position.Hikes
import io.github.jacquesfize.hikewithvertigo.position.Position
import io.github.jacquesfize.hikewithvertigo.position.PositionBar
import io.github.jacquesfize.hikewithvertigo.position.PositionButton
import io.github.jacquesfize.hikewithvertigo.render.OverviewView
import io.github.jacquesfize.hikewithvertigo.render.SceneSource
import io.github.jacquesfize.hikewithvertigo.state.StoredTexts
import io.github.jacquesfize.hikewithvertigo.state.TrekLoader
import io.github.jacquesfize.hikewithvertigo.ui.AppParts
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
    private val http = Http(BuildConfig.VERSION_NAME, cacheDir = File(context.cacheDir, "http"))
    private val heights = NetworkHeights(http)
    private val overpass = OverpassClient(http)
    private val tiles = MapTiles(http)

    private val loader = TrekLoader { gpx, onProgress ->
        val parsed = withContext(Dispatchers.Default) { GpxReader.parse(gpx.inputStream()) }
        runAnalysis(parsed, heights, overpass, onProgress)
    }

    private val scene = object : SceneSource {
        override suspend fun terrain(bounds: Bounds, origin: LonLat, cellSize: Double) = loadGrid(heights, bounds, origin, cellSize)
        override suspend fun map(layer: MapLayer, bounds: Bounds, origin: LonLat, whole: Boolean): Bitmap = tiles.load(layer, bounds, origin, whole)
    }

    private val position = Position(context, context.hikes, StoredTexts(context))
    private val slots = Slots(
        position = { PositionButton(position) }, positionBar = { trek, scored -> PositionBar(position, trek, scored) }, hike = { HikeButton(position) }, here = position,
    )

    val parts = AppParts(loader, ::scoreTrek, ::explainPoint, { OverviewView(it, scene) }, slots)
}
