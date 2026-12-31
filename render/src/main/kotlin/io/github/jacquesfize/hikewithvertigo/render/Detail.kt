package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.Area
import android.os.Handler
import android.os.Looper
import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.HeightAt
import io.github.jacquesfize.hikewithvertigo.core.HeightGrid
import io.github.jacquesfize.hikewithvertigo.core.LonLat
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.longestSide
import io.github.jacquesfize.hikewithvertigo.core.pad
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Cells per side: the value of the web app for phones. */
private const val SIDE = 260
/** Wait once the camera rests, ms. */
private const val DELAY = 350L

/** Ground of the overview, finer where a sharp square is loaded. Never changes, so any thread may read it. */
internal class Ground(val coarse: HeightGrid?, val fine: HeightGrid? = null) : HeightAt {
    override fun at(x: Double, y: Double): Double {
        val f = if (fine == null) Double.NaN else sampleHeight(fine, x, y)
        return if (!f.isNaN() || coarse == null) f else sampleHeight(coarse, x, y)
    }
}

/** Sharp square laid over the overview around the place being looked at. */
internal class Patch(val area: Area, val grid: HeightGrid, val mesh: TerrainMesh, val image: MapImage) {
    /** Cell centres stop half a cell short of the bounds: overlap slightly rather than leave a gap. */
    val hole = area.bounds.pad(-1.5 * area.cell)
}

/** The overview map the square is laid over. */
internal class DetailBase(
    val ground: Ground, val origin: LonLat, val layer: MapLayer,
    /** Metres per pixel of its picture. */
    val resolution: Double,
    val shown: Bounds?,
    /** Area around the selected section: a hike saved for offline use holds exactly this one up close. */
    val saved: Area?,
)

/** Loads the square. [base] answers null while the overview is not ready, or while nothing may be asked for. [onLoad] shows it. */
internal class Detail(
    scope: CoroutineScope, private val source: SceneSource, private val density: Float,
    private val camera: () -> Camera, private val base: () -> DetailBase?, private val onLoad: suspend (Patch) -> Unit,
    /** The square shown is the right one, with the camera at rest. */
    private val onSettled: () -> Unit,
) {
    // Silent: the coarse map stays usable meanwhile, and stays if loading fails
    private val jobs = Jobs(scope) {}
    private val timer = Handler(Looper.getMainLooper())
    private val check = Runnable(::load)
    /** Square being loaded. */
    private var pending: Bounds? = null

    /** Call on every frame: checks once the camera has come to rest. */
    fun schedule() {
        timer.removeCallbacks(check)
        timer.postDelayed(check, DELAY)
    }

    /** No check until the next [schedule]; a square being loaded goes on. */
    fun pause() = timer.removeCallbacks(check)

    fun cancel() {
        pause()
        jobs.cancelAll()
        pending = null
    }

    /** Loads a square when the overview is too blurry at the place being looked at. */
    private fun load() {
        val overview = base() ?: return
        val area = overview.ground.coarse?.bounds ?: return
        val view = camera()
        val look = lookPoint(view, overview.ground)
        if (view.unit(look.distance) / density > overview.resolution * 0.7) return
        val bounds = detailBounds(look, view.aspect, area)
        val known = pending ?: overview.shown
        if (known != null && stillFits(known, bounds)) {
            if (pending == null) onSettled()
            return
        }
        val saved = overview.saved?.takeIf {
            look.x > it.bounds.minX && look.x < it.bounds.maxX && look.y > it.bounds.minY && look.y < it.bounds.maxY
        }
        open(Area(bounds, bounds.longestSide / SIDE), overview) {
            if (saved != null && (overview.shown == null || !stillFits(overview.shown, saved.bounds))) open(saved, overview) {}
        }
    }

    private fun open(area: Area, overview: DetailBase, onError: () -> Unit) {
        pending = area.bounds
        jobs.run("detail", onError = { pending = null; onError() }) {
            val patch = coroutineScope {
                val image = async(Dispatchers.Default) { source.map(overview.layer, area.bounds, overview.origin, whole = true) }
                val ground = async(Dispatchers.Default) {
                    val grid = source.terrain(area.bounds, overview.origin, area.cell)
                    // Without network only part of the square may be saved: holes would replace a complete map
                    check(grid.data.none { it.isNaN() }) { "Incomplete terrain" }
                    val blended = blendEdges(grid, Ground(overview.ground.coarse))
                    blended to buildTerrain(blended)
                }
                val (grid, mesh) = ground.await()
                Patch(area, grid, mesh, MapImage(image.await()))
            }
            onLoad(patch)
            pending = null
        }
    }
}
