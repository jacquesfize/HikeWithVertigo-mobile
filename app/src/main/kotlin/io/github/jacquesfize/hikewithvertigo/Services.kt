package io.github.jacquesfize.hikewithvertigo

import android.app.Application
import android.graphics.Bitmap
import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.LonLat
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.Plants
import io.github.jacquesfize.hikewithvertigo.core.TrackSample
import io.github.jacquesfize.hikewithvertigo.core.explainPoint
import io.github.jacquesfize.hikewithvertigo.core.loadGrid
import io.github.jacquesfize.hikewithvertigo.core.loadPlants
import io.github.jacquesfize.hikewithvertigo.core.runAnalysis
import io.github.jacquesfize.hikewithvertigo.core.scoreTrek
import io.github.jacquesfize.hikewithvertigo.data.CoverTiles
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
import io.github.jacquesfize.hikewithvertigo.render.WalkView
import io.github.jacquesfize.hikewithvertigo.state.OfflineHikes
import io.github.jacquesfize.hikewithvertigo.state.StoredTexts
import io.github.jacquesfize.hikewithvertigo.state.TrekLoader
import io.github.jacquesfize.hikewithvertigo.state.isOffline
import io.github.jacquesfize.hikewithvertigo.ui.AppParts
import io.github.jacquesfize.hikewithvertigo.ui.OfflinePart
import io.github.jacquesfize.hikewithvertigo.ui.Slots
import io.github.jacquesfize.hikewithvertigo.ui.walkSlots
import io.github.jacquesfize.hikewithvertigo.update.GitHubReleases
import io.github.jacquesfize.hikewithvertigo.update.UpdateDialog
import io.github.jacquesfize.hikewithvertigo.update.UpdateRows
import io.github.jacquesfize.hikewithvertigo.update.Updates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
    private val heights = NetworkHeights(http, heightCacheBytes(Runtime.getRuntime().maxMemory()))
    private val overpass = SavedOsm(saved, OverpassClient(http))
    private val tiles = MapTiles(http)
    private val cover = CoverTiles(http)
    val offline = OfflineHikes(context, saved, HikeSaver(http, saved))

    private val loader = TrekLoader { gpx, onProgress ->
        val parsed = withContext(Dispatchers.Default) { GpxReader.parse(gpx.inputStream()) }
        val watched = WatchedHeights(heights)
        val trek = runAnalysis(parsed, watched, overpass, onProgress)
        // Gaps hide difficult sections: better no result than one that is too low. What did arrive is kept, so
        // trying again is quick. Places IGN does not cover are no fault: it answers that it knows nothing there
        watched.fault?.let { throw it }
        trek
    }

    private val scene = object : SceneSource {
        override suspend fun terrain(bounds: Bounds, origin: LonLat, cellSize: Double) = loadGrid(heights, bounds, origin, cellSize)
        override suspend fun map(layer: MapLayer, bounds: Bounds, origin: LonLat, whole: Boolean, close: Boolean): Bitmap =
            tiles.load(layer, bounds, origin, whole, close)
        override suspend fun plants(bounds: Bounds, origin: LonLat, trail: List<TrackSample>, woods: Bounds?) =
            if (woods == null) loadPlants(heights, cover, bounds, origin, trail)
            else loadPlants(heights, cover, bounds, origin, trail, Plants.MOST_WOODS, woods)
    }

    private val exports = Exports()
    private val position = Position(context, context.hikes, StoredTexts(context))
    private val walk = walkSlots { WalkView(it, scene) }
    /**
     * Null for the debug and trial apps, which have another id and key: the published APK would come beside them.
     * A build for F-Droid must do without it too, and without REQUEST_INSTALL_PACKAGES: F-Droid updates its apps itself.
     */
    private val updates = if (BuildConfig.BUILD_TYPE != "release") null else Updates(
        GitHubReleases(http), StoredTexts(context), File(context.cacheDir, "updates"), BuildConfig.VERSION_NAME,
        { context.hikes.current.value != null }, context::isOffline, CoroutineScope(SupervisorJob() + Dispatchers.Main),
    )
    private val slots = Slots(
        savedHikes = { OfflinePart(offline) }, exports = { exports.Buttons(it) }, position = { PositionButton(position) },
        positionBar = { trek, scored, adjusted -> PositionBar(position, trek, scored, adjusted) }, hike = { HikeButton(position) }, here = position,
        walkButton = walk.walkButton, overMap = walk.overMap, walking = walk.walking,
        updateRows = updates?.let { { UpdateRows(it) } }, updateDialog = updates?.let { { UpdateDialog(it, context.hikes.current) } },
    )

    val parts = AppParts(loader, ::scoreTrek, ::explainPoint, { OverviewView(it, scene).also(exports::follow) }, slots)
}

/** Small phones give an app 48 MB in all: heights kept for later must leave room for two 3D views. */
internal fun heightCacheBytes(heap: Long) = (heap / 4).coerceAtMost(48L * 1024 * 1024)
