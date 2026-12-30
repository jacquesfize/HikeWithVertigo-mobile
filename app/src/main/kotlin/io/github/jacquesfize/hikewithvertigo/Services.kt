package io.github.jacquesfize.hikewithvertigo

import android.app.Application
import android.content.Context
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
import io.github.jacquesfize.hikewithvertigo.exports.Exports
import io.github.jacquesfize.hikewithvertigo.render.OverviewView
import io.github.jacquesfize.hikewithvertigo.render.SceneSource
import io.github.jacquesfize.hikewithvertigo.state.TrekLoader
import io.github.jacquesfize.hikewithvertigo.ui.AppParts
import io.github.jacquesfize.hikewithvertigo.ui.Slots
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class HikeApplication : Application() {
    val services by lazy { Services(this) }
}

/** Joins the modules. One for the whole app: request limits and downloaded terrain are shared by the analysis and the map. */
class Services(context: Context) {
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

    private val exports = Exports()

    val parts = AppParts(
        loader, ::scoreTrek, ::explainPoint, { OverviewView(it, scene).also(exports::follow) },
        Slots(exports = { exports.Buttons(it) }),
    )
}
