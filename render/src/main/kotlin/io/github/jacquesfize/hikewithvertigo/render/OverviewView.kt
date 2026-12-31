package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.Area
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.MotionEvent
import android.widget.FrameLayout
import io.github.jacquesfize.hikewithvertigo.core.HeightAt
import io.github.jacquesfize.hikewithvertigo.core.HeightGrid
import io.github.jacquesfize.hikewithvertigo.core.Here
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.core.Section
import io.github.jacquesfize.hikewithvertigo.core.Spot
import io.github.jacquesfize.hikewithvertigo.core.TrekAnalysis
import io.github.jacquesfize.hikewithvertigo.core.headingAt
import io.github.jacquesfize.hikewithvertigo.core.longestSide
import io.github.jacquesfize.hikewithvertigo.core.overBridges
import io.github.jacquesfize.hikewithvertigo.core.overviewArea
import io.github.jacquesfize.hikewithvertigo.core.sectionArea
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.withContext

/** Closest zoom, metres. */
private const val CLOSEST = 80.0
internal const val SIGN = 24f
/** Distance between stacked signs, as a share of their size. */
internal const val SIGN_STEP = 1.08f
private const val PIN = 38f
private const val DOT = 18f
private const val HERE = 24f
/** Farthest view when the map starts to follow the person, metres. */
private const val FOLLOW_FROM = 600.0

/**
 * The whole trail on its terrain, in 3D. Loads when attached to a window, frees everything when detached, and
 * comes back to the same view when attached again.
 */
@SuppressLint("ViewConstructor")
class OverviewView(context: Context, private val source: SceneSource) : FrameLayout(context), Overview {
    override var listener: OverviewListener? = null

    /** Terrain of the whole hike. */
    private class Base(val grid: HeightGrid, val mesh: TerrainMesh, var image: MapImage? = null, var layer: MapLayer? = null)
    private class Pin(val picture: String, val index: Int)

    private val density = resources.displayMetrics.density
    private val scope = MainScope()
    private val jobs = Jobs(scope) { listener?.onLoading(it) }
    /** Laying the trail again takes a moment only: not worth telling. */
    private val quiet = Jobs(scope) {}
    private val orbit = Orbit { ValueAnimator.areAnimatorsEnabled() }

    private var trek: TrekAnalysis? = null
    private var scored: ScoredTrek? = null
    private var selected: Section? = null
    /** The camera was sent to a point, away from the selected section. */
    private var visiting = false
    private var layer = MapLayer.IGN
    private var contours = false
    private var plantsShown = false
    /** Seen from straight above. */
    private var flat = false
    /** Last direction of north told to the listener. */
    private var north = Float.NaN
    private var hovered: Int? = null
    private var here: Here? = null
    private var hereAt: Vec3? = null
    private var ring: RingLayer? = null
    private var following = false
    /**
     * The camera stands where following put it, also after following has ended, until the person or a chosen place
     * moves it. Nothing may load around it: the map services would learn where the person walks.
     */
    private var led = false
    /** The position is left out of pictures: they are made to be shared. */
    private var capturing = false
    /** The map already came closer to the person. */
    private var near = false
    private var insetTop = 0
    private var insetBottom = 0
    private var insetRight = 0
    private var insetLeft = 0
    /** The camera already shows this hike: loading it again must not move it. */
    private var placed = false

    private var base: Base? = null
    private var patch: Patch? = null
    private var ground = Ground(null)
    private var plants: PlantField? = null
    /** The square whose plants were asked for: failures are not asked for again and again. */
    private var planted: Patch? = null
    /** Scenery: neither its loading nor its failure is worth telling. */
    private val planting = Jobs(scope) {}
    private var trail: TrailGeometry? = null
    private var runs = emptyList<Run>()
    /** Equipment along the trail and its shapes, which do not change with the ground. */
    private var gear = emptyMap<Gear, MeshData>()
    private var models = emptyList<StandingModel>()
    private var pins = emptyList<Pin>()
    /** Metres per pixel of the overview picture; infinite until it is loaded. */
    private var mapResolution = Double.POSITIVE_INFINITY

    private val altitudes = Altitudes(
        scope, density, { orbit.camera }, { ground }, { trail?.points.orEmpty() },
        { base?.let { orbit.camera.distance + it.mesh.bounds.longestSide * 1.5 } ?: 0.0 }, ::redraw,
    )
    private val detail = Detail(scope, source, density, { orbit.camera }, ::detailBase, ::showPatch, ::loadPlants)
    private val gestures = Gestures(context, density, orbit, { !flat }, ::onTap) {
        endFollow()
        led = false
        redraw()
    }

    private val scene = object : Scene {
        override fun onFrame(dt: Double): Boolean {
            val moving = orbit.update(dt)
            // On the way from the person to another place, a slow frame must not pass for a rest
            if (moving || following || led) detail.pause() else detail.schedule()
            altitudes.update()
            reportNorth()
            reportSpots()
            return moving
        }
        override fun frame() = buildFrame()
        override fun onResize(width: Int, height: Int) = applySize(width, height)
        override fun onFailure() { listener?.onError(SceneError.GRAPHICS) }
        override fun onPictureLost(image: MapImage) {
            if (base?.image === image) {
                base?.image = null
                loadImage()
            }
            if (patch?.image === image) dropPatch()
        }
    }
    private val stage = if (Stage.supported(context)) Stage(context, scene) else null

    /** Pictures drawn so far, to check that nothing is drawn at rest. */
    internal val drawn get() = stage?.drawn ?: 0
    internal val camera get() = orbit.camera
    internal val sharp get() = patch != null
    internal val planted3d get() = plants?.count ?: 0

    init {
        if (stage != null) addView(stage, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        else post { listener?.onError(SceneError.GRAPHICS) }
    }

    override fun setTrek(trek: TrekAnalysis?, scored: ScoredTrek?) {
        // Called again on each change of the screen: the same hike must not load twice
        if (trek === this.trek) {
            this.scored = scored
            applyLevels()
            return
        }
        release()
        this.trek = trek
        this.scored = scored
        selected = null
        visiting = false
        hovered = null
        here = null
        endFollow()
        led = false
        placed = false
        redraw()
        load()
    }

    override fun setLevels(scored: ScoredTrek) {
        this.scored = scored
        applyLevels()
    }

    override fun setLayer(layer: MapLayer) {
        if (layer == this.layer) return
        this.layer = layer
        // Two different maps side by side would be confusing
        dropPatch()
        mapResolution = Double.POSITIVE_INFINITY
        loadImage()
    }

    override fun setContours(shown: Boolean) {
        if (shown == contours) return
        contours = shown
        altitudes.show(shown)
    }

    override fun setPlants(shown: Boolean) {
        if (shown == plantsShown) return
        plantsShown = shown
        if (!shown) dropPlants()
        // Loading waits for the camera to rest, and for the end of following: see [loadPlants]
        redraw()
    }

    override fun setFlat(flat: Boolean) {
        if (flat == this.flat) return
        this.flat = flat
        // Around the person the camera stays where following put it, so nothing loads: see [led]
        orbit.flatten(flat, reframe = trail != null && !led)
        redraw()
    }

    override fun zoom(k: Double) {
        if (trail == null) return
        orbit.zoom(k)
        redraw()
    }

    override fun faceNorth() {
        if (trail == null) return
        orbit.faceNorth()
        redraw()
    }

    override fun select(section: Section?) {
        val same = section?.id == selected?.id && !visiting
        selected = section
        // Settings may refresh the section object: keep the camera the person chose
        if (!same) {
            endFollow()
            showSelection(smooth = true)
        }
        redraw()
    }

    override fun unselect() {
        selected = null
        // The camera is not on the whole trail: asking for it must move
        visiting = true
        redraw()
    }

    override fun visit(from: Int, to: Int) {
        val t = trail ?: return
        if (t.points.isEmpty()) return
        val a = from.coerceIn(t.points.indices)
        val b = to.coerceIn(a, t.points.size - 1)
        visiting = true
        endFollow()
        led = false
        // Kept from the current view, so that the person does not lose their bearings
        val c = orbit.camera
        val side = Direction(c.position.x - c.target.x, c.target.z - c.position.z)
        orbit.show({ if (a == b) pointView(a) else stretchView(a, b, side) }, smooth = true)
        redraw()
    }

    override fun hover(sample: Int?) {
        if (sample == hovered) return
        hovered = sample
        redraw()
    }

    override fun setHere(here: Here?, follow: Boolean) {
        if (!follow || !following) near = false
        // A square on its way would be laid, or asked for, while the person walks
        if (follow && !following) {
            detail.cancel()
            cancelPlanting()
        }
        following = follow
        this.here = here
        placeHere()
        keepInView()
        redraw()
    }

    override fun setInsets(top: Int, bottom: Int, right: Int, left: Int) {
        if (top == insetTop && bottom == insetBottom && right == insetRight && left == insetLeft) return
        insetTop = top
        insetBottom = bottom
        insetRight = right
        insetLeft = left
        applySize(width, height)
        redraw()
    }

    override suspend fun capture(): Bitmap? {
        // The old map under the credits of the new one would be wrong
        if (trail == null || jobs.active("tiles")) return null
        val (top, bottom) = insetTop to insetBottom
        capturing = true
        val all = try {
            stage?.capture()
        } finally {
            capturing = false
            redraw()
        } ?: return null
        val free = all.height - top - bottom
        // Panels that leave a thin strip would cut the trail away
        if (free == all.height || free < all.width / 3) return all
        return Bitmap.createBitmap(all, 0, top, all.width, free).also { if (it !== all) all.recycle() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        load()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        release()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (stage == null || trail == null) return super.onTouchEvent(event)
        // A list or a pager around the map must not take the gesture over
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        return gestures.onTouch(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    // Loading

    private fun load() {
        val trek = trek ?: return
        if (stage == null || !isAttachedToWindow || trail != null) return
        val area = overviewArea(trek)
        jobs.run("terrain", onError = {
            // Without terrain the trail alone still shows its shape
            if (trail == null) quiet.run("trail") { build(trek, area, null) }
            listener?.onError(SceneError.TERRAIN)
        }) {
            val next = withContext(Dispatchers.Default) {
                val grid = source.terrain(area.bounds, trek.origin, area.cell)
                Base(grid, buildTerrain(grid, skirt = true))
            }
            build(trek, area, next)
            loadImage()
        }
    }

    private suspend fun build(trek: TrekAnalysis, area: Area, next: Base?) {
        val heights = Ground(next?.grid)
        val shapes = withContext(Dispatchers.Default) { buildModels(gearOf(trek)) }
        val line = trailOn(trek, shapes.keys, heights, area.cell)
        base = next
        gear = shapes
        orbit.setArea(area.bounds, { x, y -> ground.at(x, y) }, CLOSEST)
        lay(heights, line)
        pins = endPins(line.points, trek.bounds.longestSide)
        if (placed) orbit.settle() else showSelection(smooth = false)
        placed = true
        keepInView()
    }

    private suspend fun trailOn(trek: TrekAnalysis, gear: Set<Gear>, heights: Ground, step: Double) =
        withContext(Dispatchers.Default) {
            buildTrail(trek.samples, overBridges(heights, gear.mapNotNull { it.span }), step)
        }

    /** Ground, trail and equipment change together, or they would float or sink for a moment. */
    private fun lay(heights: Ground, line: TrailGeometry) {
        ground = heights
        trail = line
        val surface = overBridges(heights, gear.keys.mapNotNull { it.span })
        models = trek?.let { t -> gear.map { (g, mesh) -> StandingModel(g, mesh, t, surface) } }.orEmpty().filter { it.known }
        applyLevels()
        altitudes.refresh()
        placeHere()
    }

    /** On the ground as it is drawn now. Nothing is shown outside the terrain: there is no ground to stand on. */
    private fun placeHere() {
        val h = here
        val points = trail?.points
        val inside = h != null && base?.mesh?.bounds.let { it == null || h.x in it.minX..it.maxX && h.y in it.minY..it.maxY }
        if (h == null || points.isNullOrEmpty() || !inside) {
            hereAt = null
            ring = null
            return
        }
        val height = ground.at(h.x, h.y).let { g -> if (!g.isNaN()) g else points.minBy { hypot(it.x - h.x, it.z + h.y) }.y }
        hereAt = toWorld(h.x, h.y, height)
        ring = RingLayer(buildRing(h.x, h.y, h.accuracy, ground, height), if (h.fresh) Pictures.BLUE else Pictures.GREY)
    }

    /** Moves only once the person nears the border: a map that slides at each step is tiring, and drains the battery. */
    private fun keepInView() {
        val at = hereAt?.takeIf { following } ?: return
        val camera = orbit.camera
        val p = camera.project(at)
        val middle = p.seen && abs(p.x - (camera.width / 2 - camera.offsetX)) < camera.width * freeAcross / 4 &&
            abs(p.y - (camera.height / 2 - camera.offsetY)) < camera.height * free / 4
        if (middle && near) return
        // A zoom or a turn under way still counts
        val offset = orbit.offset.let { it * if (near) 1.0 else min(1.0, FOLLOW_FROM / it.length) }
        near = true
        led = true
        visiting = true
        orbit.show({ View(at, at + offset) }, smooth = true)
    }

    private fun endFollow() {
        if (!following) return
        following = false
        listener?.onFollowEnd()
    }

    private fun endPins(points: List<Vec3>, size: Double): List<Pin> {
        if (points.isEmpty()) return emptyList()
        // A loop gets one shared marker instead of two on top of each other
        val loop = (points.first() - points.last()).length < max(40.0, size * 0.02)
        return if (loop) listOf(Pin(Pictures.LOOP, 0)) else listOf(Pin(Pictures.END, points.size - 1), Pin(Pictures.START, 0))
    }

    private fun loadImage() {
        val trek = trek ?: return
        val target = base ?: return
        val wanted = layer
        jobs.run("tiles", onError = {
            target.image = null
            target.layer = null
            redraw()
            listener?.onError(SceneError.TILES)
        }) {
            val image = MapImage(withContext(Dispatchers.Default) { source.map(wanted, target.mesh.bounds, trek.origin) })
            target.image = image
            target.layer = wanted
            mapResolution = target.mesh.bounds.let { it.maxX - it.minX } / image.width
            redraw()
        }
    }

    private fun detailBase(): DetailBase? {
        val trek = trek ?: return null
        if (base == null || mapResolution.isInfinite() || following || led) return null
        return DetailBase(ground, trek.origin, layer, mapResolution, patch?.area?.bounds, selected?.let { sectionArea(trek, it) })
    }

    private suspend fun showPatch(next: Patch) {
        val trek = trek ?: return
        val heights = Ground(ground.coarse, next.grid)
        val line = trailOn(trek, gear.keys, heights, max(2.0, next.area.cell))
        quiet.cancel("trail")
        patch = next
        lay(heights, line)
    }

    /** Called by [detail], which stays silent while nothing may be asked for. */
    private fun loadPlants() {
        val trek = trek ?: return
        val square = patch ?: return
        if (!plantsShown || flat || planted === square || plantGrowth(orbit.camera) == 0f) return
        planted = square
        val heights = ground
        planting.run("plants", onError = {
            // Those of an earlier square stand on other ground
            plants = null
            redraw()
        }) {
            plants = withContext(Dispatchers.Default) { buildPlants(source.plants(square.area.bounds, trek.origin, trek.samples), heights, square.mesh.origin) }
            redraw()
        }
    }

    private fun cancelPlanting() {
        if (!planting.active("plants")) return
        planting.cancelAll()
        planted = null
    }

    private fun dropPlants() {
        planting.cancelAll()
        planted = null
        plants = null
    }

    /** Back to the overview alone. */
    private fun dropPatch() {
        detail.cancel()
        dropPlants()
        val trek = trek ?: return
        if (patch == null) return
        patch = null
        ground = Ground(ground.coarse)
        altitudes.refresh()
        redraw()
        quiet.run("trail") { lay(ground, trailOn(trek, gear.keys, ground, overviewArea(trek).cell)) }
    }

    private fun release() {
        jobs.cancelAll()
        quiet.cancelAll()
        detail.cancel()
        dropPlants()
        altitudes.clear()
        orbit.stop()
        base = null
        patch = null
        trail = null
        hereAt = null
        ring = null
        ground = Ground(null)
        runs = emptyList()
        gear = emptyMap()
        models = emptyList()
        pins = emptyList()
        mapResolution = Double.POSITIVE_INFINITY
    }

    // Views

    private val free get() = if (height == 0) 1.0 else max(0.35, 1 - (insetTop + insetBottom).toDouble() / height)

    private val freeAcross get() = if (width == 0) 1.0 else max(0.5, 1 - (insetLeft + insetRight).toDouble() / width)

    private fun applySize(width: Int, height: Int) {
        if (width == 0 || height == 0) return
        orbit.resize((width / density).toDouble(), (height / density).toDouble(), (insetBottom - insetTop) / 2.0 / density, (insetRight - insetLeft) / 2.0 / density, ready = trail != null)
    }

    private fun showSelection(smooth: Boolean) {
        if (trail == null) return
        val section = usable(selected)
        visiting = false
        led = false
        orbit.show(if (section != null) ({ sectionView(section) }) else ::wholeTrail, smooth)
    }

    /** A section of older settings may point past the trail. */
    private fun usable(section: Section?) = section?.takeIf { it.end < (trail?.points?.size ?: 0) }

    /** Shows all [points] from a side and a height, or from straight above with north up. */
    private fun framed(points: List<Vec3>, target: Vec3, from: Direction, elevation: Int, closest: Double, heightAt: HeightAt, margin: Double) =
        if (flat) frameView(orbit.camera, points, target, Direction(0.0, -1.0), 88, closest, { _, _ -> Double.NaN }, margin, free, freeAcross)
        else frameView(orbit.camera, points, target, from, elevation, closest, heightAt, margin, free, freeAcross)

    private fun wholeTrail(): View {
        val b = trek!!.bounds
        val points = trail!!.points
        val middle = (points.minOf { it.y } + points.maxOf { it.y }) / 2
        val target = toWorld((b.minX + b.maxX) / 2, (b.minY + b.maxY) / 2, middle)
        return framed(points, target, Direction(0.0, -1.0), 48, 300.0, { _, _ -> Double.NaN }, 1.2)
    }

    private fun sectionView(section: Section): View {
        val points = trail!!.points
        val out = dropDirection(trek!!, section, ground)
        val peak = points[section.peak]
        // Include the ground below the edge, so the void is in the picture; not all of a high
        // cliff, or the path would become tiny
        val below = listOf(20.0, 45.0, 70.0).map { d ->
            val x = peak.x + out.x * d
            val y = -peak.z + out.y * d
            val h = ground.at(x, y)
            toWorld(x, y, if (h.isNaN()) peak.y else max(h, peak.y - 70))
        }
        val target = peak.copy(y = peak.y - ((peak.y - below[1].y) / 2).coerceIn(0.0, 35.0))
        // A quarter view shows depth better than facing the slope straight on
        return framed(points.subList(section.start, section.end + 1) + below, target, out.turned(25 * PI / 180), 24, 260.0, ground, 1.2)
    }

    /** From beside the trail, on the lower side, where nothing stands in front. */
    private fun pointView(index: Int): View {
        val s = trek!!.samples[index]
        val h = headingAt(trek!!.samples, index)
        val lower = if (ground.at(s.x + h.y * 30, s.y - h.x * 30) < ground.at(s.x - h.y * 30, s.y + h.x * 30)) 1 else -1
        // A quarter view shows a shape better than its side
        val from = Direction(h.y * lower - h.x * 0.6, -h.x * lower - h.y * 0.6)
        val target = trail!!.points[index].let { it.copy(y = it.y + 4) }
        return framed(listOf(target), target, from, 25, 110.0, ground, 1.15)
    }

    /** A stretch of trail seen from a given side, high enough for its sections to stand apart. */
    private fun stretchView(from: Int, to: Int, side: Direction): View {
        val points = trail!!.points.subList(from, to + 1)
        val target = Vec3(
            (points.minOf { it.x } + points.maxOf { it.x }) / 2, (points.minOf { it.y } + points.maxOf { it.y }) / 2,
            (points.minOf { it.z } + points.maxOf { it.z }) / 2,
        )
        val length = hypot(side.x, side.y)
        val direction = if (length > 1) Direction(side.x / length, side.y / length) else Direction(0.0, -1.0)
        return framed(points, target, direction, 46, 260.0, ground, 1.5)
    }

    // Drawing

    private fun redraw() { stage?.invalidate3d() }

    private fun levels() = scored?.levels?.takeIf { it.size == trek?.samples?.size }

    private fun applyLevels() {
        runs = trail?.let { levelRuns(it.starts, levels()) }.orEmpty()
        redraw()
    }

    private fun buildFrame(): Frame {
        val b = base
        val line = trail
        val terrains = buildList {
            if (b != null) add(TerrainLayer(b.mesh, b.image, relief(b.layer), patch?.hole))
            patch?.let { add(TerrainLayer(it.mesh, it.image, relief(layer))) }
        }
        val outlined = usable(selected)?.let { s ->
            line?.starts?.let { Run(it[s.start], it[s.end] - it[s.start], s.level) }?.takeIf { it.count > 0 }
        }
        val distance = orbit.camera.distance
        return Frame(
            orbit.camera, terrains, line?.let { TrailLayer(it, runs, outlined) }, sprites(line), if (contours) density else 0f,
            distance + orbit.extent * 0.2, distance + orbit.extent * 4, density, ring.takeIf { !capturing },
            equipment = models.map { it.layer(orbit.camera) }, equipmentRelief = relief(layer),
            // From straight above they would only hide the map
            plants = plants?.takeIf { !flat }?.let { field -> plantGrowth(orbit.camera).takeIf { it > 0 }?.let { PlantLayer(field, it, behindTrail = true) } },
        )
    }

    private fun sprites(line: TrailGeometry?): List<Sprite> = buildList {
        addAll(altitudes.sprites())
        val points = line?.points ?: return@buildList
        for (m in models) {
            val top = m.top(orbit.camera)
            m.gear.signs.forEachIndexed { i, kind ->
                add(Sprite(Pictures.equipment(kind), top, SIGN * density, SIGN * density, SIGN * (0.5f + i * SIGN_STEP) * density))
            }
        }
        // Start and end stay above equipment
        for (p in pins) add(Sprite(p.picture, points[p.index], PIN * Pictures.PIN_RATIO * density, PIN * density, PIN * 0.46f * density))
        // Above the rest: where am I is the first question
        if (!capturing) hereAt?.let { add(Sprite(if (here?.fresh == true) Pictures.HERE else Pictures.HERE_OLD, it, HERE * density, HERE * density, hidden = Hidden.SHOWN)) }
        hovered?.let(points::getOrNull)?.let { add(Sprite(Pictures.DOT, it, DOT * density, DOT * density, hidden = Hidden.SHOWN)) }
    }

    private fun reportNorth() {
        val back = orbit.camera.position - orbit.camera.target
        val now = (atan2(back.x, back.z) * 180 / PI).toFloat()
        if (abs(now - north) < 0.5f) return
        north = now
        listener?.onNorth(now)
    }

    /** Tells where the trail and the hardest point of each section stand on screen. */
    private fun reportSpots() {
        val listener = listener ?: return
        val points = trail?.points
        if (points == null || levels() == null) return listener.onSpots(emptyList(), FloatArray(0))
        val view = orbit.camera
        val spots = scored!!.sections.map { s ->
            val p = view.project(points[s.peak])
            Spot(s.id, (p.x * density).toFloat(), (p.y * density).toFloat(), p.seen && isClear(points[s.peak], view.position, ground))
        }
        // Enough to know what a label would hide, even on a very long trail
        val step = max(1, ceil(points.size / 400.0).toInt())
        val line = FloatArray((points.size + step - 1) / step * 2)
        var n = 0
        for (i in points.indices step step) {
            val p = view.project(points[i])
            if (!p.seen) continue
            line[n++] = (p.x * density).toFloat()
            line[n++] = (p.y * density).toFloat()
        }
        listener.onSpots(spots, line.copyOf(n))
    }

    private fun onTap(x: Double, y: Double) {
        performClick()
        val points = trail?.points ?: return
        if (levels() == null) return
        nearestSection(scored!!.sections, points, orbit.camera, x, y).let { if (it != null) listener?.onSelect(it.id) else listener?.onTapBeside() }
    }
}
