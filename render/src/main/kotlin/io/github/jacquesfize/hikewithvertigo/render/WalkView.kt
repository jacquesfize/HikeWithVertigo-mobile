package io.github.jacquesfize.hikewithvertigo.render

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout
import io.github.jacquesfize.hikewithvertigo.core.Area
import io.github.jacquesfize.hikewithvertigo.core.HeightAt
import io.github.jacquesfize.hikewithvertigo.core.HeightGrid
import io.github.jacquesfize.hikewithvertigo.core.LEVEL_COLORS
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.SURROUNDINGS
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.core.Section
import io.github.jacquesfize.hikewithvertigo.core.TrackSample
import io.github.jacquesfize.hikewithvertigo.core.TrekAnalysis
import io.github.jacquesfize.hikewithvertigo.core.closeMapBounds
import io.github.jacquesfize.hikewithvertigo.core.closeMapCentre
import io.github.jacquesfize.hikewithvertigo.core.closeMapHelps
import io.github.jacquesfize.hikewithvertigo.core.pad
import io.github.jacquesfize.hikewithvertigo.core.sectionArea
import io.github.jacquesfize.hikewithvertigo.core.stretchArea
import io.github.jacquesfize.hikewithvertigo.core.surroundingsArea
import io.github.jacquesfize.hikewithvertigo.core.woodsArea
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** The path stays this far from the border of its terrain, metres. */
private const val EDGE = 20.0
/** Metres left when the next block starts loading: about 20 s of walking, as long as IGN may take. */
private const val LOOK_AHEAD = 120.0
/** The distant landscape is replaced once the walker is this far from its centre, metres. */
private const val FAR_REACH = 800.0
/** A short press still makes a few steps, ms. */
private const val SHORTEST = 500L
/** A finger is wider than a sign, dp. */
private const val SIGN_TOUCH = 24.0
/** The sharp map moves once the walker is this many samples (about 10 m each) from its centre: a little more than half way to the next one. */
private const val SHARP_REACH = 7
/** Trees beyond the block need heap for a moment. Small phones, which give an app 48 MB in all, do without them. */
private const val WOODS_HEAP = 128L * 1024 * 1024

/**
 * Eye-level view starting on one section, on terrain as fine as the source allows. Loads when attached to a
 * window, frees everything when detached. Lies over the overview, which waits underneath.
 */
@SuppressLint("ViewConstructor")
class WalkView(context: Context, private val source: SceneSource) : FrameLayout(context), Walk {
    override var listener: WalkListener? = null

    private class Shown(val trek: TrekAnalysis, val scored: ScoredTrek, val section: Section)
    /** Detailed terrain around the walker, with what stands on it. */
    private class Block(
        /** Sample in its middle. */
        val start: Int,
        val grid: HeightGrid, val mesh: TerrainMesh, val path: WalkPath?, val equipment: EquipmentModels, val models: MeshData?, var band: MeshData?,
        var image: MapImage? = null, var layer: MapLayer? = null,
    )
    /** Coarse landscape around the walker, centred on x and y, fitted around each new block. */
    private class Far(val x: Double, val y: Double, val grid: HeightGrid, val mesh: TerrainMesh, val image: MapImage? = null, val layer: MapLayer? = null)

    /** Sharp map around sample [centre]. */
    private class Sharp(val centre: Int, val layer: MapLayer, val map: CloseMap)

    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val flick = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    /** Loading ahead stays silent until the walker has to wait for it. */
    private var busy = false
    private var ahead = false
    private var told = false
    private val jobs = Jobs(MainScope()) { busy = it; tellLoading() }
    /** Scenery: neither its loading nor its failure is worth telling. */
    private val planting = Jobs(MainScope()) {}
    /** Silent too: without it the map is only less sharp. */
    private val sharpening = Jobs(MainScope()) {}
    private val timer = Handler(Looper.getMainLooper())

    private var shown: Shown? = null
    private var layer = MapLayer.PHOTO
    private var insetBottom = 0
    private val walker = Walker { ValueAnimator.areAnimatorsEnabled() }
    private var block: Block? = null
    /** Last view, kept while the terrain of another place loads. */
    private var frozen: Camera? = null
    private var far: Far? = null
    private var sharp: Sharp? = null
    /** The last one asked for, so that one that failed is not asked for at every step. */
    private var sharpAsked: Pair<Int, MapLayer>? = null
    private var plantsShown = false
    /** Those of the block before stay until the new ones come: they are the same where both overlap. */
    private var plants: PlantField? = null
    private var failed = false
    private var imageFailed = false
    /** The stretch ahead could not be loaded; tried again at the next move. */
    private var aheadFailed = false
    private var movingSince = 0L

    private var tapped: Sign? = null
    private var tip: EquipmentTip? = null

    private val scene = object : Scene {
        override fun onFrame(dt: Double): Boolean {
            if (walker.advance(dt)) {
                if (walker.direction != 0) lookAhead(walker.direction)
                sharpen()
                tellLoading()
                giveUp()
                report()
            }
            followSign()
            return walker.active
        }
        override fun frame() = buildFrame()
        override fun onResize(width: Int, height: Int) {}
        override fun onFailure() { listener?.onError(SceneError.GRAPHICS) }
        override fun onPictureLost(image: MapImage) {
            if (block?.image === image) {
                block?.image = null
                loadImage()
            }
            if (sharp?.map?.image === image) {
                sharp = null
                sharpAsked = null
                sharpen()
            }
            far?.let {
                if (it.image !== image) return
                far = Far(it.x, it.y, it.grid, it.mesh)
                loadSurroundings()
            }
        }
    }
    private val stage = if (Stage.supported(context)) Stage(context, scene, above = true) else null

    internal val drawn get() = stage?.drawn ?: 0
    internal val holds get() = stage?.holds ?: 0
    internal val dist get() = walker.dist
    internal val camera get() = view()
    internal val tellsPictures get() = block?.image != null && far?.image != null
    internal val sharpAt get() = sharp?.map?.bounds
    internal val planted3d get() = plants?.count ?: 0
    internal val signs get() = block?.equipment?.signs.orEmpty()

    init {
        if (stage != null) addView(stage, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        else post { listener?.onError(SceneError.GRAPHICS) }
    }

    override fun show(trek: TrekAnalysis, scored: ScoredTrek, section: Section, from: Double) {
        val before = shown
        shown = Shown(trek, scored, section)
        // A change of settings keeps the same stretch: only the colours differ
        if (before != null && before.trek === trek && before.section.id == section.id) {
            if (before.scored !== scored) block?.let { it.band = band(it.path, it.equipment.surface, it.mesh) }
            return redraw()
        }
        release()
        walker.leave(from)
        load()
    }

    override fun setLayer(layer: MapLayer) {
        if (layer == this.layer) return
        this.layer = layer
        loadImage()
        sharpen()
        loadSurroundings()
    }

    override fun setPlants(shown: Boolean) {
        if (shown == plantsShown) return
        plantsShown = shown
        planting.cancelAll()
        plants = null
        loadPlants()
        redraw()
    }

    override fun play() {
        val now = shown ?: return
        if (walker.path == null || walker.playing) return
        walker.moving = 0
        aheadFailed = false
        if (abs(walker.dist - now.section.endDist) < 1 || walker.atTrailEnd(1)) seek(now.section.startDist)
        walker.goal = now.scored.sections.find { it.endDist > walker.dist + 1 }?.endDist ?: Double.POSITIVE_INFINITY
        walker.playing = true
        report()
        redraw()
    }

    override fun pause() {
        if (!walker.playing) return
        walker.playing = false
        report()
        tellLoading()
    }

    override fun move(direction: Int) {
        // Someone who has turned round walks the other way
        if (direction != 0) walk(if (cos(walker.yaw) < 0) -direction else direction) else letGo()
    }

    override fun seek(dist: Double) {
        val samples = shown?.trek?.samples ?: return
        val path = block?.path ?: return
        if (dist in path.from..path.to) {
            if (walker.path == null) {
                // Back before the terrain of another place has come
                jobs.cancel("terrain")
                walker.arrive(samples, path)
            }
            walker.standAt(dist)
            sharpen()
            report()
            redraw()
        } else {
            // The walk had left this place: its terrain has to come back first. Meanwhile the view stays as it is.
            frozen = view() ?: frozen
            walker.leave(dist)
            report()
            load()
        }
    }

    override fun retry() {
        if (failed) return load()
        if (imageFailed) loadImage()
        if (sharp == null) sharpAsked = null
        sharpen()
        if (aheadFailed) {
            aheadFailed = false
            for (direction in listOf(1, -1)) if (walker.left(direction) == 0.0) lookAhead(direction)
        }
    }

    override fun setInsets(bottom: Int) {
        if (bottom == insetBottom) return
        insetBottom = bottom
        redraw()
    }

    suspend fun capture(): Bitmap? = stage?.capture()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (block == null) load()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        release()
    }

    /** The finger may be lifted elsewhere, for instance over a dialog. */
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) letGo()
    }

    // Walking

    private fun walk(way: Int) {
        if (walker.path == null) return
        timer.removeCallbacksAndMessages(null)
        movingSince = SystemClock.uptimeMillis()
        aheadFailed = false
        pause()
        walker.moving = way
        redraw()
    }

    private fun letGo() {
        timer.removeCallbacksAndMessages(null)
        if (walker.moving == 0) return
        timer.postDelayed({
            walker.moving = 0
            tellLoading()
            redraw()
        }, max(0, movingSince + SHORTEST - SystemClock.uptimeMillis()))
    }

    private fun report() {
        keepScreenOn = walker.direction != 0
        listener?.onWalk(walker.dist, walker.playing, walker.atTrailEnd(1) || walker.atTrailEnd(-1))
    }

    private fun tellLoading() {
        val loading = busy && (!ahead || walker.blocked() != 0)
        if (loading == told) return
        told = loading
        listener?.onLoading(loading)
    }

    /** Stops the walker who has reached terrain that could not be loaded. */
    private fun giveUp() {
        if (!aheadFailed || walker.blocked() == 0) return
        walker.moving = 0
        pause()
        listener?.onError(SceneError.TERRAIN)
    }

    // Loading

    private fun release() {
        jobs.cancelAll()
        planting.cancelAll()
        plants = null
        sharpening.cancelAll()
        sharp = null
        sharpAsked = null
        timer.removeCallbacksAndMessages(null)
        walker.leave(walker.dist)
        walker.playing = false
        walker.moving = 0
        keepScreenOn = false
        block = null
        frozen = null
        far = null
        failed = false
        imageFailed = false
        aheadFailed = false
        tapped = null
        followSign()
        redraw()
    }

    private fun band(path: WalkPath?, surface: HeightAt, mesh: TerrainMesh) = path?.let { buildPathBand(it, shown?.scored?.levels, surface, mesh.origin) }

    /** Stands the trail and its equipment on a new block. */
    private suspend fun build(trek: TrekAnalysis, grid: HeightGrid, start: Int): Block = withContext(Dispatchers.Default) {
        val mesh = buildTerrain(grid, skirt = true)
        val equipment = placeEquipment(trek, grid.bounds, { x, y -> sampleHeight(grid, x, y) }, mesh.origin)
        val path = buildWalkPath(trek.samples, start, grid.bounds.pad(-EDGE), equipment.surface)
        Block(start, grid, mesh, path, equipment, equipment.mesh?.build(), band(path, equipment.surface, mesh))
    }

    /** Terrain around the walker, at a place of the section. */
    private fun load() {
        val now = shown ?: return
        if (stage == null || !isAttachedToWindow) return
        val (samples, section) = now.trek.samples to now.section
        ahead = false
        aheadFailed = false
        failed = false
        // Within the section: where the recording has a gap, two samples share one distance
        var at = section.start
        while (at < section.end && samples[at].dist < walker.dist) at++
        // The block of the section is the one saved for offline use, but a very long section goes out of it
        var area = sectionArea(now.trek, section)
        var start = section.peak
        if (at !in walkReach(samples, start, area.bounds.pad(-EDGE))) {
            area = samples[at].let { stretchArea(it.x, it.y) }
            start = at
        }
        jobs.run("terrain", onError = {
            release()
            failed = true
            listener?.onError(SceneError.TERRAIN)
        }) {
            val next = build(now.trek, if (start == section.peak) terrain(area, now.trek) else stretch(area, now.trek, start), start)
            jobs.cancel("tiles")
            jobs.cancel("surroundings")
            block = next
            frozen = null
            far = null
            plants = null
            walker.arrive(samples, next.path)
            tapped = null
            // Without a path there is nowhere to stand
            checkNotNull(next.path) { "No trail on this terrain" }
            report()
            redraw()
            loadSurroundings()
            loadImage()
            sharpen()
            loadPlants()
        }
    }

    private suspend fun terrain(area: Area, trek: TrekAnalysis) = withContext(Dispatchers.Default) { source.terrain(area.bounds, trek.origin, area.cell) }

    /** Terrain outside the block of the section. Offline only part of it may be saved: the walker would cross a hole. */
    private suspend fun stretch(area: Area, trek: TrekAnalysis, start: Int) = terrain(area, trek).also { grid ->
        val reach = walkReach(trek.samples, start, area.bounds.pad(-EDGE))
        check(reach.none { i -> sampleHeight(grid, trek.samples[i].x, trek.samples[i].y).isNaN() }) { "Incomplete terrain" }
    }

    private suspend fun picture(layer: MapLayer, grid: HeightGrid, trek: TrekAnalysis) =
        MapImage(withContext(Dispatchers.Default) { source.map(layer, grid.bounds, trek.origin) })

    private fun loadImage() {
        val trek = shown?.trek ?: return
        val target = block ?: return
        val wanted = layer
        imageFailed = false
        jobs.run("tiles", onError = {
            imageFailed = true
            target.image = null
            target.layer = null
            redraw()
            listener?.onError(SceneError.TILES)
        }) {
            target.image = picture(wanted, target.grid, trek)
            target.layer = wanted
            redraw()
        }
    }

    /** Keeps a sharp map under the walker. The last one stays until the next has come. */
    private fun sharpen() {
        val trek = shown?.trek ?: return
        val path = walker.path ?: return
        val inner = block?.grid?.bounds ?: return
        if (!closeMapHelps(layer, inner)) return
        val at = path.sampleAt(walker.dist)
        val asked = sharpAsked
        if (asked != null && asked.second == layer && abs(asked.first - at) <= SHARP_REACH && trek.samples[asked.first].segment == trek.samples[at].segment) return
        val wanted = layer
        val centre = closeMapCentre(trek.samples, at)
        sharpAsked = centre to wanted
        sharpening.run("sharp") {
            val bounds = closeMapBounds(trek.samples[centre])
            val image = MapImage(withContext(Dispatchers.Default) { source.map(wanted, bounds, trek.origin, whole = true, close = true) })
            sharp = Sharp(centre, wanted, CloseMap(image, bounds))
            redraw()
        }
    }

    private fun Far.fits(at: TrackSample) = hypot(x - at.x, y - at.y) < FAR_REACH

    private suspend fun loadFar(at: TrackSample, trek: TrekAnalysis, inner: HeightGrid): Far {
        val grid = terrain(surroundingsArea(at.x, at.y), trek)
        return Far(at.x, at.y, grid, fit(grid, inner))
    }

    private suspend fun fit(grid: HeightGrid, inner: HeightGrid) = withContext(Dispatchers.Default) { buildTerrain(grid, around = inner) }

    /** Without the distant landscape the block would end in empty mist and look like a bigger void than it is. */
    private fun loadSurroundings() {
        val trek = shown?.trek ?: return
        val inner = block?.grid ?: return
        val at = trek.samples[block?.start ?: return]
        val wanted = layer
        // Decoration only: the detailed terrain reports its own errors
        jobs.run("surroundings") {
            val ground = far?.takeIf { it.fits(at) } ?: loadFar(at, trek, inner).also {
                far = it
                redraw()
            }
            if (ground.layer == wanted) return@run
            val image = picture(wanted, ground.grid, trek)
            far = Far(ground.x, ground.y, ground.grid, ground.mesh, image, wanted)
            redraw()
        }
    }

    private fun loadPlants() {
        val trek = shown?.trek ?: return
        val target = block ?: return
        if (!plantsShown) return
        // Those of the block before reach over this one: dropping them would make the far ones blink
        val wide = Runtime.getRuntime().maxMemory() >= WOODS_HEAP
        var older = plants != null
        planting.run("plants", onError = {
            if (older) plants = null
            redraw()
        }) {
            suspend fun plant(landscape: HeightGrid?) {
                val bounds = target.grid.bounds
                val next = withContext(Dispatchers.Default) {
                    val woods = landscape?.let { woodsArea(bounds) }
                    buildPlants(source.plants(bounds, trek.origin, trek.samples, woods), Ground(landscape, target.grid), target.mesh.origin)
                }
                plants = next
                older = false
                redraw()
            }
            if (!older || !wide) plant(null)
            if (!wide) return@run
            // Distant trees stand on the distant landscape
            while (far == null && jobs.active("surroundings")) delay(200)
            val done = far?.let { orNull { plant(it.grid) } }
            // Offline only those of the block are saved
            if (done == null && older) plant(null)
        }
    }

    /** Loads the rest of the trail before the walker gets there. */
    private fun lookAhead(direction: Int) {
        val path = walker.path ?: return
        val trek = shown?.trek ?: return
        if (jobs.active("terrain") || aheadFailed) return
        if (walker.playing && walker.goal <= path.to) return
        if (walker.left(direction) <= LOOK_AHEAD && goesOn(trek.samples, if (direction > 0) path.last else path.first, direction)) loadAhead(trek, path, direction)
    }

    /** Replaces the block by one around the end of the loaded path, once complete, so that the walk goes on unbroken. */
    private fun loadAhead(trek: TrekAnalysis, path: WalkPath, direction: Int) {
        val start = if (direction > 0) path.last else path.first
        val at = trek.samples[start]
        val area = stretchArea(at.x, at.y)
        val wanted = layer
        ahead = true
        jobs.run("terrain", onError = {
            aheadFailed = true
            giveUp()
        }) {
            val old = far
            val (next, nextFar) = coroutineScope {
                val image = async(Dispatchers.Default) { orNull { MapImage(source.map(wanted, area.bounds, trek.origin)) } }
                val landscape = async { if (old != null && old.fits(at)) null else orNull { terrain(surroundingsArea(at.x, at.y), trek) } }
                val farImage = async { landscape.await()?.let { grid -> orNull { picture(wanted, grid, trek) } } }
                val grid = stretch(area, trek, start)
                val block = build(trek, grid, start).also {
                    it.image = image.await()
                    it.layer = wanted.takeIf { _ -> it.image != null }
                }
                val picture = farImage.await()
                // Around the new block, the old landscape is still better than none
                val around = landscape.await()?.let { Far(at.x, at.y, it, fit(it, grid), picture, wanted.takeIf { picture != null }) }
                    ?: old?.let { Far(it.x, it.y, it.grid, fit(it.grid, grid), it.image, it.layer) }
                block to around
            }
            val way = checkNotNull(next.path) { "No trail on this terrain" }
            // Sent elsewhere meanwhile
            if (walker.dist !in way.from..way.to) return@run
            jobs.cancel("tiles")
            jobs.cancel("surroundings")
            // The colours may have changed meanwhile
            next.band = band(next.path, next.equipment.surface, next.mesh)
            block = next
            // Its map may have come meanwhile
            far = far?.takeIf { it.grid === nextFar?.grid && it.image != null }?.let { Far(it.x, it.y, it.grid, nextFar!!.mesh, it.image, it.layer) } ?: nextFar
            tapped = null
            walker.switchTo(way)
            imageFailed = next.image == null
            if (imageFailed) listener?.onError(SceneError.TILES)
            report()
            redraw()
            // The map may have been changed, or still have been on the way
            if (!imageFailed && next.layer != layer) loadImage()
            sharpen()
            loadSurroundings()
            loadPlants()
        }
    }

    private suspend fun <T> orNull(work: suspend () -> T): T? = try {
        work()
    } catch (e: Exception) {
        currentCoroutineContext().ensureActive()
        null
    } catch (e: OutOfMemoryError) {
        currentCoroutineContext().ensureActive()
        null
    }

    // Looking around

    /** Finger holding an arrow down; a second one can look around meanwhile. */
    private var holding = -1
    private var looking = -1
    private var speed: VelocityTracker? = null
    private var lastX = 0f
    private var lastY = 0f
    private var startX = 0f
    private var startY = 0f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (walker.path == null) return super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            speed?.recycle()
            speed = VelocityTracker.obtain()
        }
        speed?.addMovement(event)
        val i = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                if (event.actionMasked == MotionEvent.ACTION_DOWN) { holding = -1; looking = -1 }
                val x = (event.getX(i) / density).toDouble()
                val y = (event.getY(i) / density).toDouble()
                val way = if (holding < 0) arrows()?.at(x, y) ?: 0 else 0
                if (way != 0) {
                    holding = event.getPointerId(i)
                    walk(way)
                } else if (looking < 0) {
                    looking = event.getPointerId(i)
                    // A touch stops the view, as it does for a list
                    walker.rest()
                    lastX = event.getX(i)
                    lastY = event.getY(i)
                    startX = lastX
                    startY = lastY
                    tapped = signAt(x, y)
                    redraw()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val k = event.findPointerIndex(looking)
                if (k >= 0 && height > 0) {
                    val (x, y) = event.getX(k) to event.getY(k)
                    // A drag moves the view, not the attention
                    if (hypot(x - startX, y - startY) > slop) tapped = null
                    turn(x - lastX, y - lastY, walker::look)
                    lastX = x
                    lastY = y
                    redraw()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val id = event.getPointerId(i)
                if (id == holding) { holding = -1; letGo() }
                if (id == looking) {
                    looking = -1
                    speed?.let {
                        it.computeCurrentVelocity(1000)
                        val (vx, vy) = it.getXVelocity(id) to it.getYVelocity(id)
                        if (hypot(vx, vy) > flick && hypot(event.getX(i) - startX, event.getY(i) - startY) > slop) turn(vx, vy, walker::fling)
                    }
                    redraw()
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
            }
            MotionEvent.ACTION_CANCEL -> { holding = -1; looking = -1; letGo() }
        }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            speed?.recycle()
            speed = null
        }
        return true
    }

    /** Pixels, or pixels per second. */
    private fun turn(x: Float, y: Float, act: (Double, Double) -> Unit) =
        walker.turn((x / density).toDouble(), (y / density).toDouble(), (width / density).toDouble(), (height / density).toDouble(), act)

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    /** The sign under a finger, the closest to the camera first. */
    private fun signAt(x: Double, y: Double): Sign? {
        val view = view() ?: return null
        return block?.equipment?.signs.orEmpty().map { it to middle(it, view) }
            .filter { (_, p) -> p.seen && max(abs(x - p.x), abs(y - p.y)) <= SIGN_TOUCH }
            // Signs of one place are as far as each other: the finger decides
            .minWithOrNull(compareBy({ (_, p) -> p.depth }, { (_, p) -> hypot(x - p.x, y - p.y) }))?.first
    }

    /** Middle of the icon on screen: it stands above its point. */
    private fun middle(sign: Sign, view: Camera) = view.project(sign.position).let { ScreenPoint(it.x, it.y - SIGN * (0.5 + sign.stack * SIGN_STEP), it.depth, it.seen) }

    private fun followSign() {
        val view = view()
        val next = tapped?.let { sign ->
            view?.let { middle(sign, it) }?.takeIf { it.seen }?.let { EquipmentTip(sign.kind, (it.x * density).toFloat(), (it.y * density).toFloat()) }
        }
        val same = next?.kind == tip?.kind && next?.x == tip?.x && next?.y == tip?.y
        tip = next
        if (!same) listener?.onEquipment(next)
    }

    // Drawing

    private fun redraw() { stage?.invalidate3d() }

    private fun view(): Camera? {
        if (width == 0 || height == 0) return null
        return walker.camera((width / density).toDouble(), (height / density).toDouble(), insetBottom / 2.0 / density, SURROUNDINGS * 4)
    }

    internal fun arrows(): Arrows? {
        val view = view() ?: return null
        return Arrows(view, walker.heading, walker.heading + walker.yaw, (insetBottom / density).toDouble(), listOf(1, -1).filter { !walker.atTrailEnd(it) })
    }

    private fun buildFrame(): Frame? {
        val near = block ?: return null
        val view = view() ?: frozen ?: return null
        // One light for both terrains, or their border would show
        val relief = relief(near.layer)
        // It reaches over both terrains
        val close = sharp?.takeIf { it.layer == near.layer }?.map
        val terrains = listOfNotNull(
            TerrainLayer(near.mesh, near.image, relief, close = close), // While the map changes, the landscape may still wear the other one
            far?.let { TerrainLayer(it.mesh, it.image, relief, close = close?.takeIf { _ -> it.layer == near.layer }) },
        )
        val signs = near.equipment.signs.map {
            Sprite(Pictures.equipment(it.kind), it.position, SIGN * density, SIGN * density, SIGN * (0.5f + it.stack * SIGN_STEP) * density)
        }
        val origin = near.mesh.origin
        return Frame(
            view, terrains, null, signs, 0f, 300.0, 6000.0, density,
            models = near.models?.let { ColorLayer(it, origin, MODEL_COLORS, relief) }, band = near.band?.let { ColorLayer(it, origin, LEVEL_COLORS) },
            plants = plants?.let { PlantLayer(it, 1f, behindTrail = false) },
            overlays = arrows()?.shapes(walker.moving).orEmpty(), grain = near.layer == MapLayer.PHOTO,
        )
    }
}
