package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.ContourCamera
import io.github.jacquesfize.hikewithvertigo.core.ContourSpot
import android.os.Handler
import android.os.Looper
import io.github.jacquesfize.hikewithvertigo.core.HeightAt
import io.github.jacquesfize.hikewithvertigo.core.Point
import io.github.jacquesfize.hikewithvertigo.core.Point3
import io.github.jacquesfize.hikewithvertigo.core.ScreenPoint as SpotOnScreen
import io.github.jacquesfize.hikewithvertigo.core.findContourSpots
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Wait once the camera rests, ms. */
private const val DELAY = 200L
/** Of an altitude, dp. */
private const val HEIGHT = 16f

/** What :core needs of a camera to place altitudes: heights there are z, here y. Sizes are in dp. */
internal class ContourView(private val camera: Camera) : ContourCamera {
    override val width get() = camera.width
    override val height get() = camera.height
    override val fov get() = camera.fov
    override val position get() = camera.position.let { Point3(it.x, -it.z, it.y) }
    override fun project(x: Double, y: Double, z: Double) = camera.project(toWorld(x, y, z)).let { SpotOnScreen(it.x, it.y, it.seen) }
    override fun ray(px: Double, py: Double) = camera.ray(px, py).let { Point3(it.x, -it.z, it.y) }
}

/** Altitudes written along the contour lines, as on a paper map. */
internal class Altitudes(
    private val scope: CoroutineScope, private val density: Float, private val camera: () -> Camera, private val ground: () -> HeightAt,
    private val trail: () -> List<Vec3>, private val reach: () -> Double, private val onChange: () -> Unit,
) {
    private val timer = Handler(Looper.getMainLooper())
    private val placing = Runnable(::place)
    private var job: Job? = null
    private var spots = emptyList<ContourSpot>()
    private var shown = false
    /** View the altitudes were placed for. */
    private var placedFor: Camera? = null

    fun show(on: Boolean) {
        shown = on
        clear()
        onChange()
    }

    /** The ground changed: what is written may no longer lie on its line. */
    fun refresh() { placedFor = null }

    fun clear() {
        timer.removeCallbacks(placing)
        job?.cancel()
        spots = emptyList()
        placedFor = null
    }

    /** Call on every frame: finds new places once the camera rests. */
    fun update() {
        // Placing them asks for a frame itself: without the second check it would never stop
        if (!shown || camera() == placedFor) return
        timer.removeCallbacks(placing)
        timer.postDelayed(placing, DELAY)
    }

    /** Keeps them along their line while the camera moves. */
    fun sprites(): List<Sprite> {
        val view = camera()
        return spots.mapNotNull { spot ->
            val position = toWorld(spot.at.x, spot.at.y, spot.level.toDouble())
            val a = view.project(position)
            if (!a.seen || !isClear(position, view.position, ground())) return@mapNotNull null
            val b = view.project(toWorld(spot.along.x, spot.along.y, spot.level.toDouble()))
            val dx = if (abs(b.x - a.x) < 1e-6) 1e-6 else b.x - a.x
            // Never upside down. Not cut by the ground, which would hide half of a flat label
            Sprite(
                Pictures.altitude(spot.level), position, HEIGHT * Pictures.ALTITUDE_RATIO * density, HEIGHT * density,
                turn = atan(-(b.y - a.y) / dx).toFloat(), hidden = Hidden.SHOWN,
            )
        }
    }

    private fun place() {
        val view = camera()
        val heights = ground()
        val points = trail()
        val far = reach()
        placedFor = view
        job?.cancel()
        job = scope.launch {
            spots = withContext(Dispatchers.Default) {
                val step = max(1, ceil(points.size / 400.0).toInt())
                val line = points.filterIndexed { i, _ -> i % step == 0 }.map(view::project).filter { it.seen }.map { Point(it.x, it.y) }
                findContourSpots(ContourView(view), far, heights, line)
            }
            onChange()
        }
    }
}
